package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.ComponentDebuggers;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.DebugNames;
import com.lowdragmc.entitystudio.client.debug.DebugOverlay;
import com.lowdragmc.entitystudio.client.debug.DebugOverlayLayout;
import com.lowdragmc.entitystudio.client.debug.DebugSection;
import com.lowdragmc.entitystudio.client.debug.DebuggerWindow;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.debug.AbilityDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.gui.editor.example.GasExample;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemReading;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReport;
import com.lowdragmc.entitystudio.runtime.debug.DebugNetwork;
import com.lowdragmc.entitystudio.runtime.debug.DebugReceiver;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.MoverReading;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.editor.settings.AppearanceSettings;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.style.Stylesheet;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The debugger — {@code F3 + E} and its window — end to end</b>, on a body carrying <b>two of
 * everything</b>.
 *
 * <p>The player wears the gameplay example twice: once as its {@code body} (in control) and once as
 * {@code wings} (additive, so its mover only watches). That is two movers and two ability systems on one
 * body — the case the old debugger, which read "the body's" mover and ability system, could not show at
 * all. An effect goes on the {@code body} system only.
 *
 * <p>⚠️⚠️ <b>What this covers that no unit test can</b>: the numbers do not come from the client's
 * components, because the client does not have them. They come over a subscription — a surface says
 * which components it shows while it draws, a tick drains that into one message, the server reads each
 * component and pushes the readings back. Six links, and five of the six ways it can break look the same
 * from outside: an empty panel.
 *
 * <p>⭐ The checks that matter are the ones the client could not have made up — an effect the client's own
 * system does not have, a mover reading {@code authority} where this client's copy is autonomous — and
 * the ones that would pass if the debugger quietly read one component for both: the {@code wings}
 * system's reading has no effect on it, the {@code wings} mover reads as only watching.
 */
@LDLRegisterClient(
        name = "es_debugger",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class DebuggerScenario implements UIScenario {

    private static final String NAME = "DebugDemo";
    private static final String PREFAB = "es.debug.prefab";
    private static final String WINDOW_OPENED = "es.debug.window_opened";
    private static final String TAB_BEFORE = "es.debug.tab_before";
    private static final String TABS_BEFORE = "es.debug.tabs_before";
    private static final String SECTIONS_BEFORE = "es.debug.sections_before";
    private static final String SYSTEM_BEFORE = "es.debug.system_before";
    private static final String PIG_SYSTEM = "es.debug.pig_system";
    private static final String WINGS_TABS = "es.debug.wings_tabs";
    private static final String ROW_BEFORE = "es.debug.row_before";
    private static final String WINGS_ROW = "es.debug.wings_row";
    private static final String CONTEXT_ROW = "es.debug.context_row";
    private static final String PIG_TICK = "es.debug.pig_tick";
    private static final String THEME_BEFORE = "es.debug.theme_before";
    private static final String BUFF = "estest:debug_scenario_buff";
    private static final String BURNING = "state.burning";
    private static final String BODY = "body";
    private static final String WINGS = "wings";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "gameplay", "debug")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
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
        // ⚠️ The Gas example carries a mover as well as an ability system, so one prefab feeds both kinds of
        // panel — and worn twice, two of each.
        s.server("wear it as the body, and again as wings", sc -> {
            var commands = sc.server().getCommands();
            var source =
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            commands.performPrefixedCommand(source, "es mount @s " + BODY + " " + sc.get(PREFAB) + " replace");
            // additive said: worn without flags, a prefab with player controls is worn as Replace
            commands.performPrefixedCommand(source, "es mount @s " + WINGS + " " + sc.get(PREFAB) + " additive");
        });
        // ⚠️ A teardown as well as the last step: a scenario that fails half way must not leave the
        // next one a player wearing two prefabs and a pig standing in the shot.
        s.teardown("take both off, and the pig away", ctx -> {
            var server = ctx.mc().getSingleplayerServer();
            if (server == null) {
                return;
            }
            server.execute(() -> {
                var players = server.getPlayerList().getPlayers();
                if (players.isEmpty()) {
                    return;
                }
                var source = players.getFirst()
                        .createCommandSourceStack()
                        .withPermission(4)
                        .withSuppressedOutput();
                server.getCommands().performPrefixedCommand(source, "es unmount @s " + BODY);
                server.getCommands().performPrefixedCommand(source, "es unmount @s " + WINGS);
                server.getCommands().performPrefixedCommand(source, "kill @e[type=minecraft:pig]");
                server.getCommands().performPrefixedCommand(source, "kill @e[type=minecraft:boat]");
            });
        });

        s.timeoutMs(30_000).waitUntil("this client has both trees, with a mover and an ability system each", ctx -> {
            int systems = clientComponents(ctx, AbilitySystemComponent.class).size();
            int movers = clientComponents(ctx, MovementComponent.class).size();
            ctx.log("client: " + systems + " ability systems, " + movers + " movers");
            return systems == 2 && movers == 2;
        });
        s.timeoutMs(30_000)
                .waitUntil(
                        "and so has the server's copy",
                        ctx -> serverSystem(ctx, BODY) != null && serverSystem(ctx, WINGS) != null);

        // ⚠️ Applied on the SERVER, to the body's system only: a lasting effect, a modifier on an
        // attribute, and a tag in the local layer.
        s.server("put something on the body's ability system", sc -> {
            AbilitySystemComponent system = serverSystem(sc.player(), BODY);
            system.applyEffect(
                    EffectSpec.of(GameplayEffects.register(EffectDef.builder(BUFF)
                            .lasting(120f)
                            .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 5f))
                            .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(BURNING)))
                            .build())),
                    0);
        });

        // ---- F3 + E ------------------------------------------------------------------------------
        // ⚠️⚠️ The harness hides the GUI, and vanilla's Gui.render returns on hideGui before NeoForge
        // fires RenderGuiEvent — so the overlay would never be asked to draw. Put it back afterwards:
        // scenarios share a process.
        s.step("show the GUI, which this scenario is about", ctx -> ctx.mc().options.hideGui = false);
        s.teardown("hide it again for everybody else", ctx -> ctx.mc().options.hideGui = true);
        s.teardown("and switch the overlay off", ctx -> DebugOverlay.setEnabled(false));

        s.step("press F3+E", ctx -> DebugOverlay.setEnabled(true));
        // ⚠️ The subscription first, separately: "no reading arrived" has six causes and five of them
        // are upstream of the reading.
        s.timeoutMs(20_000).waitUntil("the overlay asks the server to watch all four components", ctx -> {
            var watched = ctx.mc().getSingleplayerServer() == null
                    ? List.<ComponentAddress>of()
                    : DebugNetwork.watchedBy(ctx.mc().player.getUUID());
            ctx.log("watched " + watched.size() + ": " + watched);
            return watched.containsAll(addresses(ctx));
        });
        s.timeoutMs(20_000).waitUntil("and a reading of each arrives", ctx -> {
            for (ComponentAddress address : addresses(ctx)) {
                ComponentReport readings = DebugReceiver.latest(address);
                if (readings == null || !readings.found()) {
                    ctx.log("still waiting on " + address);
                    return false;
                }
            }
            return true;
        });
        s.timeoutMs(10_000).waitUntil("with the effect on the body's reading", ctx -> !abilities(ctx, BODY)
                .effects()
                .isEmpty());
        s.settleMs(300).screenshot("10_overlay_on");

        assertsSomethingTheClientCannotKnow(s);
        s.check("and the wings' ability system, read on its own, has nothing on it", ctx -> {
            AbilityDebugSnapshot wings = abilities(ctx, WINGS);
            ctx.log("wings effects: " + wings.effects().size() + ", body effects: "
                    + abilities(ctx, BODY).effects().size());
            return wings.effects().isEmpty();
        });
        theMovers(s);
        theLayout(s);

        s.step("press F3+E again", ctx -> DebugOverlay.setEnabled(false));
        // ⚠️ Waited for rather than settled past: the subscription is given up after half a second of
        // nobody looking, not on the first quiet tick — see DebugReceiver.drainWanted.
        s.timeoutMs(20_000)
                .waitUntil(
                        "the subscription is dropped when nothing is looking", ctx -> DebugNetwork.watcherCount() == 0);
        s.check("and the stale readings went with it", ctx -> addresses(ctx).stream()
                .allMatch(address -> DebugReceiver.latest(address) == null));
        s.screenshot("20_overlay_off");

        theWindow(s);
        theEditorsTheme(s);

        s.server("take both off", sc -> {
            var commands = sc.server().getCommands();
            var source =
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            commands.performPrefixedCommand(source, "es unmount @s " + BODY);
            commands.performPrefixedCommand(source, "es unmount @s " + WINGS);
            commands.performPrefixedCommand(source, "kill @e[type=minecraft:pig]");
        });
    }

    /** ⭐ The three things a client is never sent, each asserted to be in the body system's reading. */
    private void assertsSomethingTheClientCannotKnow(ScenarioBuilder s) {
        s.check("the body's reading has the effect, which this client's copy of that system does not", ctx -> {
            AbilityDebugSnapshot snapshot = abilities(ctx, BODY);
            AbilitySystemComponent own = clientSystem(ctx, BODY);
            ctx.log("effects in the reading: " + snapshot.effects().size() + "; this client's copy: "
                    + (own == null
                            ? "none"
                            : own.active().size() + ", mirror="
                                    + (!own.active().isEmpty()
                                            && own.active().getFirst().isMirror())));
            return snapshot.effects().stream().anyMatch(e -> e.id().equals(BUFF));
        });
        s.check("and the modifier that effect put on max health, naming it", ctx -> {
            AbilityDebugSnapshot snapshot = abilities(ctx, BODY);
            for (AbilityDebugSnapshot.Attribute attribute : snapshot.attributes()) {
                if (!attribute.id().equals(AttributeSets.MAX_HEALTH)) {
                    continue;
                }
                ctx.log(attribute.id() + " base " + attribute.base() + " current " + attribute.current() + " terms "
                        + attribute.modifiers().size());
                if (attribute.modifiers().isEmpty()) {
                    return false;
                }
                AbilityDebugSnapshot.Effect from =
                        snapshot.effectOf(attribute.modifiers().getFirst());
                return attribute.isModified() && from != null && from.id().equals(BUFF);
            }
            return false;
        });
        s.check("and the tag it granted, marked as one no client was told", ctx -> {
            for (AbilityDebugSnapshot.Tag tag : abilities(ctx, BODY).tags()) {
                if (tag.name().equals(BURNING)) {
                    ctx.log("tag " + tag.name() + " replicated=" + tag.replicated());
                    return !tag.replicated();
                }
            }
            return false;
        });
    }

    /**
     * ⭐ <b>Each mover's reading is the server's, and its own</b>: the body's says {@code authority} and
     * drives; the wings' only watches — which a debugger reading one mover twice could never say.
     */
    private void theMovers(ScenarioBuilder s) {
        s.check("the body's mover reads as the server's copy, not this client's", ctx -> {
            MoverDebugSnapshot mover = movers(ctx, BODY);
            MovementComponent own = clientMover(ctx, BODY);
            ctx.log("reading: role " + mover.header().role() + ", "
                    + mover.header().driver()
                    + ", mode " + mover.mode().current() + "; this client's copy: "
                    + (own == null ? "none" : own.role()));
            return mover.header().role().equals("authority")
                    && mover.header().driving()
                    && own != null
                    && own.role() != MovementRole.AUTHORITY;
        });
        s.check("and the wings' mover reads as only watching", ctx -> {
            MoverDebugSnapshot wings = movers(ctx, WINGS);
            ctx.log("wings: driving=" + wings.header().driving() + ", "
                    + wings.header().driver());
            return !wings.header().driving() && wings.header().driver().startsWith("observing");
        });
    }

    /**
     * ⭐ <b>The layout</b>: the ability systems on the left, both in one card; the movers on the right,
     * both in one card, against its edge; everything on the screen and nothing over anything else.
     */
    private void theLayout(ScenarioBuilder s) {
        s.check("two ability blocks on the left, two mover blocks on the right, nothing overlapping", ctx -> {
            List<DebugOverlayLayout.Placed> cards = DebugOverlay.lastLayoutForTests();
            int width = ctx.mc().getWindow().getGuiScaledWidth();
            int height = ctx.mc().getWindow().getGuiScaledHeight();
            StringBuilder where = new StringBuilder("screen " + width + "x" + height);
            boolean fine = !cards.isEmpty();
            int abilityBlocks = 0;
            int moverBlocks = 0;
            DebugOverlayLayout.Placed right = null;
            for (int i = 0; i < cards.size(); i++) {
                DebugOverlayLayout.Placed card = cards.get(i);
                where.append("\n  ")
                        .append(card.side())
                        .append(' ')
                        .append(card.boxLeft())
                        .append("..")
                        .append(card.boxRight())
                        .append(" x ")
                        .append(card.boxTop())
                        .append("..")
                        .append(card.boxBottom())
                        .append("  ")
                        .append(card.lines().getFirst().text());
                fine &= card.boxLeft() >= 0 && card.boxRight() <= width && card.boxBottom() <= height;
                for (int j = i + 1; j < cards.size(); j++) {
                    fine &= !card.overlaps(cards.get(j));
                }
                for (var line : card.lines()) {
                    if (line.colour() != DebugLine.COMPONENT) {
                        continue;
                    }
                    where.append("\n    ").append(line.text());
                    if (card.side() == ComponentDebugger.Side.LEFT
                            && line.text().contains("Ability System")) {
                        abilityBlocks++;
                    }
                    if (card.side() == ComponentDebugger.Side.RIGHT
                            && line.text().contains("Movement")) {
                        moverBlocks++;
                    }
                }
                if (card.side() == ComponentDebugger.Side.RIGHT && right == null) {
                    right = card;
                }
            }
            ctx.log(where.toString());
            return fine
                    && abilityBlocks == 2
                    && moverBlocks == 2
                    && right != null
                    && right.x() + right.width() == width - DebugOverlayLayout.MARGIN
                    && right.lines().stream().anyMatch(line -> line.text().startsWith("Mode  "));
        });
        s.check("and each block says where it sits, so the body's and the wings' are told apart", ctx -> {
            boolean allPlaced = true;
            int wingsAbility = 0;
            int wingsMover = 0;
            for (DebugOverlayLayout.Placed card : DebugOverlay.lastLayoutForTests()) {
                for (var line : card.lines()) {
                    if (line.colour() != DebugLine.COMPONENT) {
                        continue;
                    }
                    allPlaced &= line.text().contains(" — ") && line.text().contains(" › ");
                    if (line.text().contains(WINGS + " › ")) {
                        wingsAbility += line.text().contains("Ability System") ? 1 : 0;
                        wingsMover += line.text().contains("Movement") ? 1 : 0;
                    }
                }
            }
            return allPlaced && wingsAbility == 1 && wingsMover == 1;
        });
        // ⚠️ the reading of the live game itself: the debuggers' own tests feed them made-up records, and a throw
        // in how one reads its component would show only here, as "could not describe this"
        s.check(
                "⭐ the other components the body carries — its scripts and its input — each say something, "
                        + "and none could not",
                ctx -> {
                    Set<String> kinds = new HashSet<>();
                    StringBuilder failed = new StringBuilder();
                    for (DebugOverlayLayout.Placed card : DebugOverlay.lastLayoutForTests()) {
                        for (var line : card.lines()) {
                            if (line.colour() == DebugLine.COMPONENT) {
                                kinds.add(line.text().split(" — ")[0]);
                            }
                            if (line.text().contains("could not describe")) {
                                failed.append(line.text()).append('\n');
                            }
                        }
                    }
                    ctx.log("kinds " + kinds + (failed.isEmpty() ? "" : "\nfailed:\n" + failed));
                    return failed.isEmpty() && kinds.containsAll(List.of("Script", "Player Input", "Input Context"));
                });
    }

    /**
     * <b>The debugger in a window of its own</b> — the Hierarchy, a tab per component opened from it by a
     * double-click, sections by class, tabs of two bodies side by side, and tabs closing: by their ×, and by
     * themselves when what they show is gone — but not while their prefab is merely being rebuilt.
     *
     * <p>⚠️⚠️ Headless is the case the suite runs in, and the window is redrawn by hand each poll:
     * {@code ModularUIWindow} ticks its UI while rendering, and a headless run never presents a second
     * window. A property of the rig, not of the feature. It does open there (the earlier version of
     * this scenario asserted both branches and saw {@code opened=true}).
     */
    private void theWindow(ScenarioBuilder s) {
        s.step("open the debugger window", ctx -> ctx.put(WINDOW_OPENED, DebuggerWindow.open()));
        s.teardown("close any debugger window", ctx -> DebuggerWindow.closeAll());
        s.settleMs(400);
        s.check("it opened", ctx -> {
            boolean opened = Boolean.TRUE.equals(ctx.get(WINDOW_OPENED));
            ctx.log("opened=" + opened + " windows="
                    + DebuggerWindow.openDebuggers().size());
            return opened && DebuggerWindow.openDebuggers().size() == 1;
        });
        s.check("with a title bar carrying the pin, maximise and close", ctx -> {
            String bar = window().titleBarForTests();
            ctx.log("title bar: " + bar);
            return bar.equals("attached toggles=1 buttons=2");
        });
        // ⚠️ asked of the server's own table as well: a window that opened a tab per component it could see was
        // the version before this one, and every one of them was a subscription
        s.check("⭐ no tab open until one is asked for: it says how, and asks the server for nothing", ctx -> {
            window().refreshForTests();
            var watched = DebugNetwork.watchedBy(ctx.mc().player.getUUID());
            ctx.log("tabs " + window().tabsForTests() + " watched " + watched);
            return window().tabsForTests().isEmpty() && window().showsHintForTests() && watched.isEmpty();
        });
        // ⚠️ On the rows DRAWN, not on the model: the first version of this check asked
        // DebugHierarchyNode for its children and passed while the TreeList showed a list frozen at
        // the moment the window opened
        s.timeoutMs(5_000).waitUntil("the Hierarchy draws a row for you", ctx -> {
            window().refreshForTests();
            return window().showsRowForTests(
                            DebugHierarchyNode.root().entity(ctx.mc().player.getId()));
        });
        s.step("unfold your row", ctx -> window().hierarchyForTests()
                .expandNode(DebugHierarchyNode.root().entity(ctx.mc().player.getId())));
        s.timeoutMs(5_000).waitUntil("with both mounts drawn under you", ctx -> {
            DebugHierarchyNode you =
                    DebugHierarchyNode.root().entity(ctx.mc().player.getId());
            List<String> mounts = new ArrayList<>();
            for (DebugHierarchyNode mount : you.getChildren()) {
                if (window().showsRowForTests(mount)) {
                    mounts.add(mount.mountId());
                }
            }
            ctx.log("drawn mounts " + mounts);
            return mounts.equals(List.of(BODY, WINGS));
        });

        // ---- opening tabs, by double-clicking the Hierarchy ------------------------------------------
        EsUiTest.openInDebugger(s, "the body's ability system", ctx -> clientSystem(ctx, BODY));
        s.timeoutMs(20_000).waitUntil("its tab shows the effect, the modifier and the tag", ctx -> {
            window().refreshForTests();
            String text = window().tabTextForTests(at(ctx, BODY, AbilitySystemComponent.class));
            return text.contains("debug_scenario_buff")
                    && text.contains("es:max_health")
                    && text.contains(BURNING)
                    && text.contains("server reading");
        });
        s.timeoutMs(5_000).waitUntil("⭐ and the server is asked for that one component", ctx -> {
            var watched = DebugNetwork.watchedBy(ctx.mc().player.getUUID());
            ctx.log("watched " + watched);
            return watched.equals(List.of(at(ctx, BODY, AbilitySystemComponent.class)));
        });
        s.check("an ability system's tab is its one section", ctx -> {
            List<String> titles = window().sectionTitlesForTests(at(ctx, BODY, AbilitySystemComponent.class));
            ctx.log("sections: " + titles);
            return titles.equals(List.of("es.debugger.section.ability_system"));
        });
        s.settleMs(300).screenshotSurface("40_window_ability_system", ctx -> window().surface());
        s.check("⭐ its lines are inside their foldout, and scroll when they are taller than the tab", ctx -> {
            List<String> problems = window().layoutProblemsForTests(at(ctx, BODY, AbilitySystemComponent.class));
            ctx.log("problems " + problems);
            return problems.isEmpty();
        });

        EsUiTest.openInDebugger(s, "the body's character mover", ctx -> clientMover(ctx, BODY));
        s.timeoutMs(20_000).waitUntil("its tab has the mover's lines and the character's", ctx -> {
            window().refreshForTests();
            String text = window().tabTextForTests(at(ctx, BODY, MovementComponent.class));
            return text.contains("Mode  ") && text.contains("jump ");
        });
        s.check("⭐ a character mover's tab is the mover's section and then its own, base first", ctx -> {
            List<String> titles = window().sectionTitlesForTests(at(ctx, BODY, MovementComponent.class));
            ctx.log("sections: " + titles);
            return titles.equals(List.of("es.debugger.section.mover", "es.debugger.section.character_mover"));
        });
        // ⚠️ asked of the server's own table: "only what shows costs" was claimed and never checked there
        s.timeoutMs(5_000)
                .waitUntil("⭐ only the mover is asked for now — the ability system's tab is behind it", ctx -> {
                    var watched = DebugNetwork.watchedBy(ctx.mc().player.getUUID());
                    ctx.log("watched " + watched);
                    return watched.equals(List.of(at(ctx, BODY, MovementComponent.class)));
                });
        s.settleMs(300).screenshotSurface("41_window_character_mover", ctx -> window().surface());
        s.check(
                "⭐ the mover's foldout and then the character's, one under the other, neither drawn over the other",
                ctx -> {
                    List<String> problems = window().layoutProblemsForTests(at(ctx, BODY, MovementComponent.class));
                    ctx.log("problems " + problems);
                    return problems.isEmpty();
                });

        // ---- standing on something (doc 58) ----
        s.server("stand the player on a boat", sc -> {
            var player = sc.player();
            var boat = EntityType.BOAT.create(sc.level());
            boat.moveTo(player.getX(), player.getY(), player.getZ(), 30f, 0f);
            sc.level().addFreshEntity(boat);
            player.connection.teleport(player.getX(), boat.getBoundingBox().maxY, player.getZ(), player.getYRot(), 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        s.timeoutMs(20_000).waitUntil("the mover's tab says what it stands on, and where on it", ctx -> {
            window().refreshForTests();
            String text = window().tabTextForTests(at(ctx, BODY, MovementComponent.class));
            return text.contains("es:entity")
                    && text.contains("on it at")
                    && text.contains("base captured")
                    && text.contains("after the level");
        });
        s.settleMs(300).screenshotSurface("42_window_mover_on_a_boat", ctx -> window().surface());
        s.check("and its foldouts still lie one under the other", ctx -> {
            List<String> problems = window().layoutProblemsForTests(at(ctx, BODY, MovementComponent.class));
            ctx.log("problems " + problems);
            return problems.isEmpty();
        });
        s.server("and off it again", sc -> {
            var source =
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "kill @e[type=minecraft:boat]");
        });

        s.check("two tabs, each named by its component alone — no other tab says the same", ctx -> {
            List<String> tabs = window().tabsForTests();
            ctx.log("tabs " + tabs);
            return tabs.equals(List.of("Ability System", DebugNames.component(clientMover(ctx, BODY))));
        });

        EsUiTest.openInDebugger(s, "the wings' ability system", ctx -> clientSystem(ctx, WINGS));
        s.check("⭐ a third tab beside them, and the two ability systems' now say which mount each is on", ctx -> {
            List<String> tabs = window().tabsForTests();
            ctx.log("tabs " + tabs);
            return tabs.equals(List.of(
                    "Ability System · " + BODY,
                    DebugNames.component(clientMover(ctx, BODY)),
                    "Ability System · " + WINGS));
        });
        s.timeoutMs(20_000).waitUntil("and it shows the wings' own reading — no effect on it", ctx -> {
            window().refreshForTests();
            String text = window().tabTextForTests(at(ctx, WINGS, AbilitySystemComponent.class));
            ctx.log(text);
            return text.contains("server reading") && !text.contains("debug_scenario_buff");
        });
        EsUiTest.openInDebugger(s, "the body's ability system again", ctx -> clientSystem(ctx, BODY));
        // ⚠️ counted off the panes as well: the window keeps its tabs by component, so a second one opened over the
        // first would replace it there — and stay docked, never let go of — while the window's own count said 3
        s.check("⭐ double-clicking one already open brings it forward rather than opening it twice", ctx -> {
            ctx.log("tabs " + window().tabsForTests() + ", docked " + window().dockedTabsForTests());
            return window().tabsForTests().size() == 3
                    && window().dockedTabsForTests() == 3
                    && !window().isShowingForTests(at(ctx, WINGS, AbilitySystemComponent.class));
        });

        // ---- closing one by hand -------------------------------------------------------------------
        s.step("press the × on the wings' ability system's tab", ctx -> {
            UIElement close = window().closeButtonForTests(at(ctx, WINGS, AbilitySystemComponent.class));
            ctx.require("its tab has a ×", close != null && close.isDisplayed());
            ctx.input(window()).moveTo(close).mouseDown(0).mouseUp(0);
        });
        s.check("⭐ its tab is gone — no \"close this view?\" — and the body's is called just that again", ctx -> {
            window().refreshForTests();
            List<String> tabs = window().tabsForTests();
            ctx.log("tabs " + tabs);
            return !window().isOpenForTests(at(ctx, WINGS, AbilitySystemComponent.class))
                    && tabs.equals(List.of("Ability System", DebugNames.component(clientMover(ctx, BODY))));
        });

        // ⚠️ the reading of the live game itself, each debugger's in turn: the debuggers' own tests feed them
        // made-up records, and a throw in how one reads its component would show only here
        s.step("open every component on you that has a debugger", ctx -> {
            for (ESComponent component : DebugHierarchyNode.debuggableComponents(ctx.mc().player)) {
                window().openForTests(component);
            }
        });
        // ⚠️ waited for: a tab just opened on a component the server reads says nothing until its first reading
        // comes. Each poll brings every tab forward in turn, and what one tick asked for is one subscription, so
        // the server is asked for all of them
        s.timeoutMs(20_000)
                .waitUntil(
                        "⭐ every one, brought forward in turn, has sections that built and said "
                                + "something — and no two of their tabs say the same",
                        ctx -> {
                            StringBuilder bad = new StringBuilder();
                            List<ESComponent> yours = DebugHierarchyNode.debuggableComponents(ctx.mc().player);
                            for (ESComponent component : yours) {
                                ComponentAddress at = ComponentAddress.of(component);
                                window().showForTests(at);
                                String text = window().tabTextForTests(at);
                                // its header is two lines — where and the server's state; anything said is below them
                                boolean said = text.strip().split("\n").length > 2;
                                String hidden = window().notShowingBecauseForTests(at);
                                if (!hidden.isEmpty()
                                        || !said
                                        || text.contains("failed to")
                                        || text.contains("could not")) {
                                    bad.append(component.getClass().getSimpleName())
                                            .append(hidden.isEmpty() ? "" : " (" + hidden + ")")
                                            .append(":\n")
                                            .append(text)
                                            .append('\n');
                                }
                            }
                            List<String> tabs = window().tabsForTests();
                            ctx.log(String.join("\n", tabs) + (bad.isEmpty() ? "" : "\nbad:\n" + bad));
                            return bad.isEmpty()
                                    && yours.size() >= 4
                                    && tabs.size() == yours.size()
                                    && window().dockedTabsForTests() == yours.size()
                                    && tabs.stream().distinct().count() == tabs.size();
                        });

        // ---- the prefab saved in the editor: every tree dropped, and built again on the next tick ----
        s.step("remember the body's ability system, its tab, that tab's sections and every tab open", ctx -> {
            ComponentAddress at = at(ctx, BODY, AbilitySystemComponent.class);
            window().showForTests(at);
            ctx.put(SYSTEM_BEFORE, clientSystem(ctx, BODY));
            ctx.put(TAB_BEFORE, window().tabIdentityForTests(at));
            ctx.put(SECTIONS_BEFORE, List.copyOf(window().sectionsForTests(at)));
            ctx.put(TABS_BEFORE, window().tabsForTests());
        });
        // ⚠️ and the window ticked in the gap, before the next game tick builds them: the first version of closing
        // a tab whose component is gone closed every tab on every save, and the Hierarchy, finding nothing under
        // the body, dropped its rows — and with them which were unfolded, so it folded shut on every save
        s.step(
                "⭐ reload this client's prefabs, as saving one in the editor does, and tick the window before "
                        + "they are built again",
                ctx -> {
                    DebugHierarchyNode row = DebugHierarchyNode.of(clientSystem(ctx, BODY));
                    ctx.put(ROW_BEFORE, row);
                    // a frame of the window as it is before the save, as there always is one in play
                    window().getModularUI().tick();
                    ctx.require("the body's ability system's row is drawn", window().showsRowForTests(row));
                    ESLevelRuntime.reloadPrefabs(ctx.mc().level);
                    ctx.require("the trees are down", clientSystem(ctx, BODY) == null);
                    // the window's own tick, a fresh read of the Hierarchy, and the titles rewritten — all inside the
                    // gap
                    DebugHierarchyNode.nextTickForTests();
                    window().getModularUI().tick();
                    window().relabelForTests();
                    ctx.log("tabs " + window().tabsForTests());
                    ctx.require(
                            "not one tab closed or renamed while they are",
                            window().tabsForTests().equals(ctx.get(TABS_BEFORE)));
                    ctx.require(
                            "the Hierarchy says what is there: no rows under the body while it has no trees",
                            !window().showsRowForTests(row));
                });
        s.timeoutMs(10_000)
                .waitUntil("this client built the body again — a new ability system at the same place", ctx -> {
                    AbilitySystemComponent now = clientSystem(ctx, BODY);
                    return now != null && now != ctx.get(SYSTEM_BEFORE);
                });
        s.timeoutMs(5_000).waitUntil("⭐ and the Hierarchy unfolded itself back down to its row, as it was", ctx -> {
            window().getModularUI().tick();
            DebugHierarchyNode row = ctx.get(ROW_BEFORE);
            return window().showsRowForTests(row)
                    && window().hierarchyForTests().isNodeExpanded(row.getParent());
        });
        s.check("⭐ the same tab, still open, its sections built again against the new one", ctx -> {
            window().refreshForTests();
            ComponentAddress at = at(ctx, BODY, AbilitySystemComponent.class);
            List<DebugSection> before = ctx.get(SECTIONS_BEFORE);
            List<DebugSection> now = window().sectionsForTests(at);
            boolean allNew = before.size() == now.size();
            for (int i = 0; allNew && i < now.size(); i++) {
                allNew = before.get(i) != now.get(i);
            }
            int tab = ctx.get(TAB_BEFORE);
            ctx.log("tab " + tab + " -> " + window().tabIdentityForTests(at) + ", sections " + before + " -> " + now
                    + ", tabs " + window().tabsForTests());
            return tab == window().tabIdentityForTests(at)
                    && allNew
                    && window().tabsForTests().equals(ctx.get(TABS_BEFORE));
        });
        s.timeoutMs(20_000).waitUntil("and it reads the server's again", ctx -> {
            window().refreshForTests();
            String text = window().tabTextForTests(at(ctx, BODY, AbilitySystemComponent.class));
            return text.contains("server reading") && text.contains("debug_scenario_buff");
        });
        // ⚠️ and what is unfolded again is only what went away unfolded: a row folded by hand stays folded
        s.step("fold the wings' row by its arrow", ctx -> {
            DebugHierarchyNode wings = mountRow(DebugHierarchyNode.of(clientSystem(ctx, WINGS)));
            ctx.put(WINGS_ROW, wings);
            ctx.require("it is unfolded", window().hierarchyForTests().isNodeExpanded(wings));
            UIElement arrow = window().rowForTests(wings).getChildren().getFirst();
            ctx.input(window()).moveTo(arrow).mouseDown(0).mouseUp(0);
        });
        s.step("a frame of the window", ctx -> window().getModularUI().tick());
        s.check("it folded", ctx -> !window().hierarchyForTests().isNodeExpanded(ctx.get(WINGS_ROW)));
        s.step("reload this client's prefabs again, and tick the window before they are built", ctx -> {
            ESLevelRuntime.reloadPrefabs(ctx.mc().level);
            DebugHierarchyNode.nextTickForTests();
            window().getModularUI().tick();
            ctx.require(
                    "both rows went away meanwhile",
                    !window().showsRowForTests(ctx.get(ROW_BEFORE)) && !window().showsRowForTests(ctx.get(WINGS_ROW)));
        });
        s.timeoutMs(10_000)
                .waitUntil(
                        "⭐ built again: the body's rows unfold themselves back, the wings' row folded by "
                                + "hand stays folded",
                        ctx -> {
                            window().getModularUI().tick();
                            DebugHierarchyNode row = ctx.get(ROW_BEFORE);
                            DebugHierarchyNode wings = ctx.get(WINGS_ROW);
                            var tree = window().hierarchyForTests();
                            return window().showsRowForTests(row)
                                    && tree.isNodeExpanded(row.getParent())
                                    && window().showsRowForTests(wings)
                                    && !tree.isNodeExpanded(wings);
                        });

        // ---- another body of the same prefab -------------------------------------------------------
        s.server("put a pig wearing the same prefab in front of the player", sc -> {
            var player = sc.player();
            var pig = EntityType.PIG.create(sc.level());
            pig.moveTo(player.getX() + 3, player.getY(), player.getZ() + 3, 0f, 0f);
            pig.setNoAi(true);
            sc.level().addFreshEntity(pig);
            sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            player.createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                            "es mount @e[type=minecraft:pig,limit=1,sort=nearest] " + BODY + " " + sc.get(PREFAB)
                                    + " replace");
        });
        s.timeoutMs(20_000)
                .waitUntil(
                        "this client has the pig's tree",
                        ctx -> pig(ctx) != null && DebugHierarchyNode.hasDebugger(pig(ctx)));
        // ⭐ a body that arrived after the window opened gets a row — the list is not a snapshot
        s.timeoutMs(5_000).waitUntil("⭐ and the open window's Hierarchy draws a row for it", ctx -> {
            window().refreshForTests();
            return window().showsRowForTests(DebugHierarchyNode.root().entity(pig(ctx).getId()));
        });
        EsUiTest.openInDebugger(s, "the pig's ability system", ctx -> onPig(ctx, AbilitySystemComponent.class));
        s.step(
                "remember which it is",
                ctx -> ctx.put(PIG_SYSTEM, ComponentAddress.of(onPig(ctx, AbilitySystemComponent.class))));
        s.check("⭐ tabs of two bodies side by side, and each ability system's says whose it is", ctx -> {
            List<String> tabs = window().tabsForTests();
            Entity pig = pig(ctx);
            Entity you = ctx.mc().player;
            String yours = "Ability System · " + DebugNames.entity(you) + " #" + you.getId();
            ctx.log(String.join("\n", tabs));
            return tabs.contains("Ability System · " + DebugNames.entity(pig) + " #" + pig.getId())
                    && tabs.contains(yours + " · " + BODY)
                    && tabs.contains(yours + " · " + WINGS);
        });
        s.timeoutMs(20_000).waitUntil("which reads the pig's system — not the player's buff", ctx -> {
            window().refreshForTests();
            String text = window().tabTextForTests(ctx.get(PIG_SYSTEM));
            ctx.log(text);
            return text.contains("server reading") && !text.contains("debug_scenario_buff");
        });
        s.timeoutMs(5_000).waitUntil("⭐ and only the pig's is asked for — every tab of yours is behind it", ctx -> {
            var watched = DebugNetwork.watchedBy(ctx.mc().player.getUUID());
            ctx.log("watched " + watched);
            return watched.equals(List.of(ctx.<ComponentAddress>get(PIG_SYSTEM)));
        });

        // ---- closing by themselves ------------------------------------------------------------------
        // a mount that will not build: still on the pig, so not gone at once — but not for ever either
        s.server("point the pig's body at a prefab nobody has", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es mount @e[type=minecraft:pig,limit=1,sort=nearest] " + BODY
                                + " estest:no_such_prefab replace"));
        s.timeoutMs(10_000)
                .waitUntil(
                        "this client dropped the pig's tree, and has none to build in its place",
                        ctx -> pig(ctx) != null && ESEntityRuntime.instance(pig(ctx), BODY) == null);
        s.step("note the pig's tick", ctx -> {
            window().refreshForTests();
            ctx.put(PIG_TICK, pig(ctx).tickCount);
        });
        s.check("⭐ its tab stays meanwhile — the mount is still on the pig — and says why", ctx -> {
            String text = window().tabTextForTests(ctx.get(PIG_SYSTEM));
            ctx.log(text);
            return window().isOpenForTests(ctx.get(PIG_SYSTEM)) && text.contains("being built again");
        });
        s.timeoutMs(20_000)
                .waitUntil("⭐ and closes itself once the pig has ticked its hundred without it building", ctx -> {
                    window().refreshForTests();
                    return !window().isOpenForTests(ctx.get(PIG_SYSTEM));
                });
        // counted in the pig's own ticks, so a paused or frozen game, which builds nothing, does not run it out
        s.check("not before", ctx -> {
            int ticks = pig(ctx).tickCount - ctx.<Integer>get(PIG_TICK);
            ctx.log("closed after " + ticks + " of the pig's ticks");
            return ticks >= 90;
        });
        s.server("and take the pig away", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "kill @e[type=minecraft:pig]"));
        s.check("and every tab of yours stayed, no longer saying whose", ctx -> {
            List<String> tabs = window().tabsForTests();
            ctx.log(String.join("\n", tabs));
            return tabs.size()
                            == DebugHierarchyNode.debuggableComponents(ctx.mc().player)
                                    .size()
                    && tabs.contains("Ability System · " + BODY)
                    && tabs.stream()
                            .noneMatch(
                                    tab -> tab.contains(" #" + ctx.mc().player.getId()));
        });
        s.step("remember the tabs on the wings", ctx -> {
            List<ComponentAddress> wings = new ArrayList<>();
            for (ESComponent component : DebugHierarchyNode.debuggableComponents(ctx.mc().player)) {
                ComponentAddress at = ComponentAddress.of(component);
                if (at != null && at.mountId().equals(WINGS)) {
                    wings.add(at);
                }
            }
            ctx.require("there are some", wings.size() >= 2 && wings.stream().allMatch(window()::isOpenForTests));
            ctx.put(WINGS_TABS, wings);
        });
        s.server("take the wings off", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es unmount @s " + WINGS));
        s.timeoutMs(10_000)
                .waitUntil("⭐ every tab on the wings closed itself once the mount came off — and only those", ctx -> {
                    window().refreshForTests();
                    List<ComponentAddress> wings = ctx.get(WINGS_TABS);
                    int yours = DebugHierarchyNode.debuggableComponents(ctx.mc().player)
                            .size();
                    ctx.log("tabs " + window().tabsForTests() + ", yours " + yours);
                    return wings.stream().noneMatch(window()::isOpenForTests)
                            && yours >= 2
                            && window().tabsForTests().size() == yours;
                });

        aSectionThatThrows(s);
        aRowFoldedJustAsAChildLeft(s);

        s.step("close it", ctx -> DebuggerWindow.closeAll());
        s.settleMs(300);
        s.check("and it is gone", ctx -> DebuggerWindow.openDebuggers().isEmpty());
        // ⚠️ "no debugger open costs nothing": the window's half is that nothing it started outlives it
        s.timeoutMs(20_000)
                .waitUntil(
                        "⭐ and nothing of it is left running: no subscription on the server, nothing "
                                + "held for its Hierarchy",
                        ctx -> {
                            ctx.log("watchers " + DebugNetwork.watcherCount() + ", rows remembered "
                                    + DebugHierarchyNode.rememberedForTests());
                            return DebugNetwork.watcherCount() == 0 && DebugHierarchyNode.rememberedForTests() == 0;
                        });
    }

    /** Beside an open editor it wears the editor's theme and that one alone, so a switch leaves nothing of the old. */
    private void theEditorsTheme(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.step("open the window beside the editor", ctx -> {
            AppearanceSettings appearance = appearance(ctx);
            ctx.put(THEME_BEFORE, appearance.getStylesheet());
            ctx.require("it opened", DebuggerWindow.open());
        });
        wearsTheEditorsTheme(s, "⭐ the window wears what the editor does");
        s.step("switch the editor's theme", ctx -> {
            ResourceLocation before = ctx.get(THEME_BEFORE);
            wear(
                    ctx,
                    StylesheetManager.MODERN_MERGED.equals(before)
                            ? StylesheetManager.ORE_MERGED
                            : StylesheetManager.MODERN_MERGED);
        });
        wearsTheEditorsTheme(s, "⭐ and after the switch the new theme alone");
        s.step("the theme it had, and both closed", ctx -> {
            wear(ctx, ctx.get(THEME_BEFORE));
            DebuggerWindow.closeAll();
            ctx.mc().setScreen(null);
        });
    }

    private static void wearsTheEditorsTheme(ScenarioBuilder s, String what) {
        s.timeoutMs(5_000).waitUntil(what, ctx -> {
            // follows the editor as it draws, which a headless run does not do by itself
            window().renderFrame(1f);
            List<Stylesheet> worn = window().getModularUI().getStyleEngine().globalSheets;
            List<Stylesheet> editors = EsUiTest.editor(ctx).getModularUI().getStyleEngine().globalSheets;
            Stylesheet theme =
                    StylesheetManager.INSTANCE.getStylesheet(appearance(ctx).getStylesheet());
            ctx.log(worn.size() + " sheets here, " + editors.size() + " in the editor");
            return worn.contains(theme) && List.copyOf(worn).equals(List.copyOf(editors));
        });
    }

    private static AppearanceSettings appearance(TestContext ctx) {
        return AppearanceSettings.of(EsUiTest.editor(ctx)).orElseThrow();
    }

    private static void wear(TestContext ctx, ResourceLocation theme) {
        AppearanceSettings appearance = appearance(ctx);
        appearance.setStylesheet(theme);
        appearance.onApply(EsUiTest.editor(ctx));
    }

    /**
     * ⭐ <b>A section that throws</b> is replaced by a line saying so — and is let go of as if its tab had
     * closed: told it went out of sight, then disposed. Replaced without that, a section that started
     * something when it came into sight (the blueprint's switches its instance's recording on) kept it going
     * for as long as the body lived. Another mod's debugger, added beside the shipped one: the shipped one
     * carries on.
     */
    private void aSectionThatThrows(ScenarioBuilder s) {
        s.step(
                "another mod adds a debugger to the ability system whose section throws on its first update",
                ctx -> ComponentDebuggers.register(AbilitySystemComponent.class, THROWING));
        s.teardown(
                "and takes it away again",
                ctx -> ComponentDebuggers.removeForTests(AbilitySystemComponent.class, THROWING));
        s.step("reopen the window, so the tabs are built with it", ctx -> {
            THROWING_STATE.clear();
            DebuggerWindow.closeAll();
            ctx.require("it opened", DebuggerWindow.open());
        });
        EsUiTest.openInDebugger(s, "the body's ability system", ctx -> clientSystem(ctx, BODY));
        s.timeoutMs(5_000).waitUntil("its section came into sight, threw, and was let go of", ctx -> {
            window().refreshForTests();
            ctx.log("calls " + THROWING_STATE);
            return THROWING_STATE.containsAll(List.of("shown", "threw", "hidden", "disposed"));
        });
        s.check(
                "⭐ told it went out of sight before it was disposed, once each",
                ctx -> THROWING_STATE.equals(List.of("shown", "threw", "hidden", "disposed")));
        s.check("its place says why, and the shipped section above it carries on", ctx -> {
            String text = window().tabTextForTests(at(ctx, BODY, AbilitySystemComponent.class));
            ctx.log(text);
            return text.contains("this section failed to update") && text.contains("Attributes");
        });
        s.step("close the tab with its ×", ctx -> {
            UIElement close = window().closeButtonForTests(at(ctx, BODY, AbilitySystemComponent.class));
            ctx.require("its tab has a ×", close != null && close.isDisplayed());
            ctx.input(window()).moveTo(close).mouseDown(0).mouseUp(0);
        });
        s.check("⭐ the last tab gone, its pane says again how to open one", ctx -> {
            window().refreshForTests();
            return window().tabsForTests().isEmpty()
                    && window().dockedTabsForTests() == 0
                    && window().showsHintForTests();
        });
    }

    /**
     * ⭐ <b>A row folded the moment one of its children left</b> takes that child's row with it. The tree list folded
     * by asking the model for the row's children — and a child gone from the model since its last re-diff was not
     * among them, so its row stayed drawn under a folded parent, tracked by nothing, for good (LDLib2 {@code
     * TreeList.collapseNode}; fixed there).
     */
    private void aRowFoldedJustAsAChildLeft(ScenarioBuilder s) {
        s.step(
                "take the input context off the body's root on this client, and fold the root's row before the "
                        + "window has ticked",
                ctx -> {
                    InputContextComponent context = contextOnRoot(ctx);
                    ctx.require("the body's root has an input context", context != null);
                    DebugHierarchyNode row = DebugHierarchyNode.of(context);
                    DebugHierarchyNode root = row.getParent();
                    ctx.require("its row is drawn", window().showsRowForTests(row));
                    ctx.put(CONTEXT_ROW, row);
                    context.owner().removeComponent(context);
                    // the model answers afresh: the context is gone from it, its row not yet from the tree
                    DebugHierarchyNode.nextTickForTests();
                    ctx.require("the root still has children to fold", !root.isLeaf());
                    // ⚠️ what its arrow does, called rather than clicked: a click is handled on the window's
                    // next frame, whose tick re-diffs the root first — and the fold has to land before that
                    window().hierarchyForTests().toggleNodeExpanded(root);
                    ctx.require(
                            "the root's row folded",
                            !window().hierarchyForTests().isNodeExpanded(root));
                });
        s.check(
                "⭐ and took every row it was showing with it — the context's, which had just left, too",
                ctx -> !window().showsRowForTests(ctx.get(CONTEXT_ROW)));
        s.step("give the body its input context back", ctx -> ESLevelRuntime.reloadPrefabs(ctx.mc().level));
        s.timeoutMs(10_000).waitUntil("it is back", ctx -> contextOnRoot(ctx) != null);
    }

    /** This client's input context on the body's root object itself — whose row sits right under the root's. */
    @Nullable
    private static InputContextComponent contextOnRoot(TestContext ctx) {
        PrefabInstance tree = ESEntityRuntime.instance(ctx.mc().player, BODY);
        if (tree == null || tree.root() == null) {
            return null;
        }
        for (ESComponent component : tree.root().components()) {
            if (component instanceof InputContextComponent context) {
                return context;
            }
        }
        return null;
    }

    /** What the throwing section was asked, in order. */
    private static final List<String> THROWING_STATE = new CopyOnWriteArrayList<>();

    private static final ComponentDebugger<AbilitySystemComponent> THROWING = new ComponentDebugger<>() {
        @Override
        public String titleKey() {
            return "estest.debugger.throwing";
        }

        @Override
        public void describe(DebugContext<AbilitySystemComponent> context, List<DebugLine> into) {}

        @Override
        public DebugSection createSection(DebugContext<AbilitySystemComponent> context) {
            return new DebugSection() {
                private final UIElement element = new UIElement();

                @Override
                public UIElement element() {
                    return element;
                }

                @Override
                public void onShown() {
                    THROWING_STATE.add("shown");
                }

                @Override
                public void update() {
                    THROWING_STATE.add("threw");
                    throw new IllegalStateException("a broken section");
                }

                @Override
                public void onHidden() {
                    THROWING_STATE.add("hidden");
                }

                @Override
                public void dispose() {
                    THROWING_STATE.add("disposed");
                }
            };
        }
    };

    // ------------------------------------------------------------------------------------- helpers

    private static DebuggerWindow window() {
        return DebuggerWindow.openDebuggers().getFirst();
    }

    /** This client's components of one kind on the player, mount by mount. */
    private static <T extends ESComponent> List<T> clientComponents(TestContext ctx, Class<T> type) {
        List<T> found = new ArrayList<>();
        if (ctx.mc().player == null) {
            return found;
        }
        for (ESComponent component : DebugHierarchyNode.debuggableComponents(ctx.mc().player)) {
            if (type.isInstance(component)) {
                found.add(type.cast(component));
            }
        }
        return found;
    }

    @Nullable
    private static <T extends ESComponent> T clientOn(TestContext ctx, String mount, Class<T> type) {
        Entity player = ctx.mc().player;
        PrefabInstance tree = player == null ? null : ESEntityRuntime.instance(player, mount);
        return tree == null ? null : tree.root().getComponentInChildren(type);
    }

    /** This client's copy of the player's ability system on one mount. */
    @Nullable
    private static AbilitySystemComponent clientSystem(TestContext ctx, String mount) {
        return clientOn(ctx, mount, AbilitySystemComponent.class);
    }

    @Nullable
    private static MovementComponent clientMover(TestContext ctx, String mount) {
        return clientOn(ctx, mount, MovementComponent.class);
    }

    /** Where one of the player's components is — what the window's tabs are kept by. */
    @Nullable
    private static ComponentAddress at(TestContext ctx, String mount, Class<? extends ESComponent> type) {
        ESComponent component = clientOn(ctx, mount, type);
        return component == null ? null : ComponentAddress.of(component);
    }

    /** The mount row a Hierarchy row is under. */
    private static DebugHierarchyNode mountRow(DebugHierarchyNode row) {
        DebugHierarchyNode at = row;
        while (at.kind() != DebugHierarchyNode.Kind.MOUNT) {
            at = at.getParent();
        }
        return at;
    }

    /** This client's copy of one of the pig's components. */
    @Nullable
    private static <T extends ESComponent> T onPig(TestContext ctx, Class<T> type) {
        Entity pig = pig(ctx);
        PrefabInstance tree = pig == null ? null : ESEntityRuntime.instance(pig, BODY);
        return tree == null ? null : tree.root().getComponentInChildren(type);
    }

    @Nullable
    private static Entity pig(TestContext ctx) {
        if (ctx.mc().level == null) {
            return null;
        }
        for (Entity entity : ctx.mc().level.entitiesForRendering()) {
            if (entity.getType() == EntityType.PIG && ESEntityRuntime.of(entity) != null) {
                return entity;
            }
        }
        return null;
    }

    /** The four components the overlay should be watching on the player. */
    private static List<ComponentAddress> addresses(TestContext ctx) {
        List<ComponentAddress> found = new ArrayList<>();
        for (String mount : List.of(BODY, WINGS)) {
            for (Class<? extends ESComponent> type : List.of(AbilitySystemComponent.class, MovementComponent.class)) {
                ESComponent component = clientOn(ctx, mount, type);
                ComponentAddress address = component == null ? null : ComponentAddress.of(component);
                if (address != null) {
                    found.add(address);
                }
            }
        }
        return found;
    }

    private static AbilityDebugSnapshot abilities(TestContext ctx, String mount) {
        ComponentReport readings =
                DebugReceiver.latest(ComponentAddress.of(clientOn(ctx, mount, AbilitySystemComponent.class)));
        return readings.get(AbilitySystemReading.INSTANCE);
    }

    private static MoverDebugSnapshot movers(TestContext ctx, String mount) {
        ComponentReport readings =
                DebugReceiver.latest(ComponentAddress.of(clientOn(ctx, mount, MovementComponent.class)));
        return readings.get(MoverReading.INSTANCE);
    }

    @Nullable
    private static AbilitySystemComponent serverSystem(TestContext ctx, String mount) {
        var server = ctx.mc().getSingleplayerServer();
        if (server == null || server.getPlayerList().getPlayers().isEmpty()) {
            return null;
        }
        return serverSystem(server.getPlayerList().getPlayers().getFirst(), mount);
    }

    @Nullable
    private static AbilitySystemComponent serverSystem(Entity player, String mount) {
        PrefabInstance tree = ESEntityRuntime.instance(player, mount);
        return tree == null ? null : tree.root().getComponentInChildren(AbilitySystemComponent.class);
    }
}
