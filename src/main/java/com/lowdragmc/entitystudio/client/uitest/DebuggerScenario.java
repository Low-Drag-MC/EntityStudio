package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.debug.DebugOverlay;
import com.lowdragmc.entitystudio.client.debug.DebugOverlayLayout;
import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.ComponentDebuggers;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.DebugSection;
import com.lowdragmc.entitystudio.client.debug.DebuggerWindow;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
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
import com.lowdragmc.entitystudio.runtime.debug.DebugNetwork;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReport;
import com.lowdragmc.entitystudio.runtime.debug.DebugReceiver;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MoverReading;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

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
@LDLRegisterClient(name = "es_debugger", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class DebuggerScenario implements UIScenario {

    private static final String NAME = "DebugDemo";
    private static final String PREFAB = "es.debug.prefab";
    private static final String WINDOW_OPENED = "es.debug.window_opened";
    private static final String TAB_BEFORE = "es.debug.tab_before";
    private static final String BUFF = "estest:debug_scenario_buff";
    private static final String BURNING = "state.burning";
    private static final String BODY = "body";
    private static final String WINGS = "wings";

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
        // ⚠️ The Gas example carries a mover as well as an ability system (GasExample says why: a key
        // reaches an ability only through a mover's input), so one prefab feeds both kinds of panel —
        // and worn twice, two of each.
        s.server("wear it as the body, and again as wings", sc -> {
            var commands = sc.server().getCommands();
            var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            commands.performPrefixedCommand(source, "es mount @s " + BODY + " " + sc.get(PREFAB) + " replace");
            commands.performPrefixedCommand(source, "es mount @s " + WINGS + " " + sc.get(PREFAB));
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
                var source = players.getFirst().createCommandSourceStack().withPermission(4).withSuppressedOutput();
                server.getCommands().performPrefixedCommand(source, "es unmount @s " + BODY);
                server.getCommands().performPrefixedCommand(source, "es unmount @s " + WINGS);
                server.getCommands().performPrefixedCommand(source, "kill @e[type=minecraft:pig]");
            });
        });

        s.timeoutMs(30_000).waitUntil("this client has both trees, with a mover and an ability system each", ctx -> {
            int systems = clientComponents(ctx, AbilitySystemComponent.class).size();
            int movers = clientComponents(ctx, MovementComponent.class).size();
            ctx.log("client: " + systems + " ability systems, " + movers + " movers");
            return systems == 2 && movers == 2;
        });
        s.timeoutMs(30_000).waitUntil("and so has the server's copy",
                ctx -> serverSystem(ctx, BODY) != null && serverSystem(ctx, WINGS) != null);

        // ⚠️ Applied on the SERVER, to the body's system only: a lasting effect, a modifier on an
        // attribute, and a tag in the local layer.
        s.server("put something on the body's ability system", sc -> {
            AbilitySystemComponent system = serverSystem(sc.player(), BODY);
            system.applyEffect(EffectSpec.of(GameplayEffects.define(EffectDef.builder(BUFF).lasting(120f)
                    .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 5f))
                    .component(new EffectComponents.GrantTagsToTarget(
                            GameplayTagContainer.parse(BURNING)))
                    .build())), 0);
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
            var watched = ctx.mc().getSingleplayerServer() == null ? List.<ComponentAddress>of()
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
        s.timeoutMs(10_000).waitUntil("with the effect on the body's reading",
                ctx -> !abilities(ctx, BODY).effects().isEmpty());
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
        s.timeoutMs(20_000).waitUntil("the subscription is dropped when nothing is looking",
                ctx -> DebugNetwork.watcherCount() == 0);
        s.check("and the stale readings went with it",
                ctx -> addresses(ctx).stream().allMatch(address -> DebugReceiver.latest(address) == null));
        s.screenshot("20_overlay_off");

        theWindow(s);

        s.server("take both off", sc -> {
            var commands = sc.server().getCommands();
            var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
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
                    + (own == null ? "none" : own.active().size() + ", mirror="
                    + (!own.active().isEmpty() && own.active().getFirst().isMirror())));
            return snapshot.effects().stream().anyMatch(e -> e.id().equals(BUFF));
        });
        s.check("and the modifier that effect put on max health, naming it", ctx -> {
            AbilityDebugSnapshot snapshot = abilities(ctx, BODY);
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
            ctx.log("reading: role " + mover.header().role() + ", " + mover.header().driver()
                    + ", mode " + mover.mode().current() + "; this client's copy: "
                    + (own == null ? "none" : own.role()));
            return mover.header().role().equals("authority") && mover.header().driving()
                    && own != null && own.role() != MovementRole.AUTHORITY;
        });
        s.check("and the wings' mover reads as only watching", ctx -> {
            MoverDebugSnapshot wings = movers(ctx, WINGS);
            ctx.log("wings: driving=" + wings.header().driving() + ", " + wings.header().driver());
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
                where.append("\n  ").append(card.side()).append(' ').append(card.boxLeft()).append("..")
                        .append(card.boxRight()).append(" x ").append(card.boxTop()).append("..")
                        .append(card.boxBottom()).append("  ").append(card.lines().getFirst().text());
                fine &= card.boxLeft() >= 0 && card.boxRight() <= width && card.boxBottom() <= height;
                for (int j = i + 1; j < cards.size(); j++) {
                    fine &= !card.overlaps(cards.get(j));
                }
                for (var line : card.lines()) {
                    if (line.colour() != com.lowdragmc.entitystudio.client.debug.DebugLine.COMPONENT) {
                        continue;
                    }
                    where.append("\n    ").append(line.text());
                    if (card.side() == ComponentDebugger.Side.LEFT && line.text().contains("Ability System")) {
                        abilityBlocks++;
                    }
                    if (card.side() == ComponentDebugger.Side.RIGHT && line.text().contains("Movement")) {
                        moverBlocks++;
                    }
                }
                if (card.side() == ComponentDebugger.Side.RIGHT && right == null) {
                    right = card;
                }
            }
            ctx.log(where.toString());
            return fine && abilityBlocks == 2 && moverBlocks == 2 && right != null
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
        s.check("⭐ the other components the body carries — its scripts and its input — each say something, "
                + "and none could not", ctx -> {
            java.util.Set<String> kinds = new java.util.HashSet<>();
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
     * <b>The debugger in a window of its own</b> — the Hierarchy, a tab per component, sections by
     * class, picking, and moving to another body.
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
            ctx.log("opened=" + opened + " windows=" + DebuggerWindow.openDebuggers().size());
            return opened && DebuggerWindow.openDebuggers().size() == 1;
        });
        s.check("with a title bar carrying follow, the pin, maximise and close", ctx -> {
            String bar = window().titleBarForTests();
            ctx.log("title bar: " + bar);
            return bar.equals("attached toggles=2 buttons=2");
        });

        s.timeoutMs(10_000).waitUntil("following the crosshair at nothing, it shows you: a tab per component", ctx -> {
            DebuggerWindow window = window();
            window.refreshForTests();
            ctx.log("target " + window.targetForTests() + " tabs " + window.tabsForTests());
            return window.targetForTests() == ctx.mc().player.getId() && tabsAreYourComponents(ctx);
        });
        s.check("⭐ each tab names its component, and where it sits when another tab would say the same", ctx -> {
            // the body and the wings carry the same prefab: every component has a twin on the other mount, so
            // every title says its mount — and no two say the same
            List<String> tabs = window().tabsForTests();
            ctx.log(String.join("\n", tabs));
            long body = tabs.stream().filter(tab -> tab.contains(" · " + BODY)).count();
            long wings = tabs.stream().filter(tab -> tab.contains(" · " + WINGS)).count();
            return body >= 2 && body == wings && body + wings == tabs.size()
                    && tabs.stream().distinct().count() == tabs.size()
                    && tabs.contains("Ability System · " + BODY) && tabs.contains("Ability System · " + WINGS);
        });
        s.check("⭐ a character mover's tab is the mover's section and then its own, base first", ctx -> {
            MovementComponent mover = clientMover(ctx, BODY);
            List<String> titles = window().sectionTitlesForTests(BODY, mover.id());
            ctx.log("sections: " + titles);
            return titles.equals(List.of("es.debugger.section.mover", "es.debugger.section.character_mover"));
        });
        s.check("and an ability system's tab is its one section", ctx -> {
            AbilitySystemComponent system = clientSystem(ctx, BODY);
            List<String> titles = window().sectionTitlesForTests(BODY, system.id());
            ctx.log("sections: " + titles);
            return titles.equals(List.of("es.debugger.section.ability_system"));
        });
        // ⚠️ On the rows DRAWN, not on the model: the first version of this check asked
        // DebugHierarchyNode for its children and passed while the TreeList showed a list frozen at
        // the moment the window opened
        s.timeoutMs(5_000).waitUntil("the Hierarchy draws a row for you", ctx -> {
            window().refreshForTests();
            return window().showsRowForTests(DebugHierarchyNode.root().entity(ctx.mc().player.getId()));
        });
        s.step("unfold your row", ctx -> window().hierarchyForTests()
                .expandNode(DebugHierarchyNode.root().entity(ctx.mc().player.getId())));
        s.timeoutMs(5_000).waitUntil("with both mounts drawn under you", ctx -> {
            DebugHierarchyNode you = DebugHierarchyNode.root().entity(ctx.mc().player.getId());
            List<String> mounts = new ArrayList<>();
            for (DebugHierarchyNode mount : you.getChildren()) {
                if (window().showsRowForTests(mount)) {
                    mounts.add(mount.mountId());
                }
            }
            ctx.log("drawn mounts " + mounts);
            return mounts.equals(List.of(BODY, WINGS));
        });

        s.step("show the body's ability system", ctx -> {
            AbilitySystemComponent system = clientSystem(ctx, BODY);
            window().showForTests(BODY, system.id());
        });
        s.timeoutMs(20_000).waitUntil("its tab shows the effect, the modifier and the tag", ctx -> {
            AbilitySystemComponent system = clientSystem(ctx, BODY);
            window().refreshForTests();
            String text = window().tabTextForTests(BODY, system.id());
            return text.contains("debug_scenario_buff") && text.contains("es:max_health")
                    && text.contains(BURNING) && text.contains("server reading");
        });
        // ⚠️ asked of the server's own table: "only what shows costs" was claimed and never checked there
        s.timeoutMs(5_000).waitUntil("⭐ the server is asked for the tab in front only — the three behind ask nothing",
                ctx -> {
                    var watched = DebugNetwork.watchedBy(ctx.mc().player.getUUID());
                    ctx.log("watched " + watched);
                    return watched.equals(List.of(ComponentAddress.of(clientSystem(ctx, BODY))));
                });
        s.settleMs(300).screenshotSurface("40_window_ability_system", ctx -> window().surface());
        s.check("⭐ its lines are inside their foldout, and scroll when they are taller than the tab", ctx -> {
            List<String> problems = window().layoutProblemsForTests(BODY, clientSystem(ctx, BODY).id());
            ctx.log("problems " + problems);
            return problems.isEmpty();
        });
        s.step("show the body's character mover", ctx -> window().showForTests(BODY, clientMover(ctx, BODY).id()));
        s.timeoutMs(20_000).waitUntil("its tab has the mover's lines and the character's", ctx -> {
            window().refreshForTests();
            String text = window().tabTextForTests(BODY, clientMover(ctx, BODY).id());
            return text.contains("Mode  ") && text.contains("jump ");
        });
        s.settleMs(300).screenshotSurface("41_window_character_mover", ctx -> window().surface());
        s.check("⭐ the mover's foldout and then the character's, one under the other, neither drawn over the other",
                ctx -> {
                    List<String> problems = window().layoutProblemsForTests(BODY, clientMover(ctx, BODY).id());
                    ctx.log("problems " + problems);
                    return problems.isEmpty();
                });
        s.check("⭐ every tab on you, brought forward in turn, has sections that built and said something", ctx -> {
            StringBuilder bad = new StringBuilder();
            for (ESComponent component : DebugHierarchyNode.debuggableComponents(ctx.mc().player)) {
                ComponentAddress at = ComponentAddress.of(component);
                window().showForTests(at.mountId(), at.component());
                String text = window().tabTextForTests(at.mountId(), at.component());
                if (text.contains("failed to") || text.contains("could not")) {
                    bad.append(component.getClass().getSimpleName()).append(":\n").append(text).append('\n');
                }
            }
            ctx.log(bad.isEmpty() ? "all fine" : bad.toString());
            return bad.isEmpty();
        });

        s.step("pick the wings' ability system in the Hierarchy", ctx -> {
            DebugHierarchyNode row = find(DebugHierarchyNode.root().entity(ctx.mc().player.getId()),
                    clientSystem(ctx, WINGS));
            ctx.log("row " + row);
            window().pickForTests(row);
        });
        s.check("picking brings its tab forward", ctx -> {
            AbilitySystemComponent wings = clientSystem(ctx, WINGS);
            AbilitySystemComponent body = clientSystem(ctx, BODY);
            return window().isShowingForTests(WINGS, wings.id()) && !window().isShowingForTests(BODY, body.id());
        });
        s.timeoutMs(20_000).waitUntil("and it shows the wings' own reading — no effect on it", ctx -> {
            AbilitySystemComponent wings = clientSystem(ctx, WINGS);
            window().refreshForTests();
            String text = window().tabTextForTests(WINGS, wings.id());
            ctx.log(text);
            return text.contains("server reading") && !text.contains("debug_scenario_buff");
        });

        // ---- another body of the same prefab -------------------------------------------------------
        s.server("put a pig wearing the same prefab in front of the player", sc -> {
            var player = sc.player();
            var pig = EntityType.PIG.create(sc.level());
            pig.moveTo(player.getX() + 3, player.getY(), player.getZ() + 3, 0f, 0f);
            pig.setNoAi(true);
            sc.level().addFreshEntity(pig);
            sc.server().getCommands().performPrefixedCommand(
                    player.createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                    "es mount @e[type=minecraft:pig,limit=1,sort=nearest] " + BODY + " " + sc.get(PREFAB) + " replace");
        });
        s.timeoutMs(20_000).waitUntil("this client has the pig's tree", ctx -> pig(ctx) != null
                && DebugHierarchyNode.hasDebugger(pig(ctx)));
        // ⭐ a body that arrived after the window opened gets a row — the list is not a snapshot
        s.timeoutMs(5_000).waitUntil("⭐ and the open window's Hierarchy draws a row for it", ctx -> {
            window().refreshForTests();
            return window().showsRowForTests(DebugHierarchyNode.root().entity(pig(ctx).getId()));
        });
        s.step("remember the body mover's tab", ctx -> {
            MovementComponent mover = clientMover(ctx, BODY);
            ctx.put(TAB_BEFORE, window().tabIdentityForTests(BODY, mover.id()));
        });
        s.step("pick the pig in the Hierarchy", ctx -> window().pickForTests(
                DebugHierarchyNode.root().entity(pig(ctx).getId())));
        s.check("⭐ the tabs follow it: its body's components, the wings' tabs gone", ctx -> {
            DebuggerWindow window = window();
            window.refreshForTests();
            ctx.log("target " + window.targetForTests() + " tabs " + window.tabsForTests());
            // the pig wears the body's prefab and nothing on wings: as many tabs as it has components says the
            // wings' are gone
            int pigs = DebugHierarchyNode.debuggableComponents(pig(ctx)).size();
            return window.targetForTests() == pig(ctx).getId() && pigs >= 2 && window.tabsForTests().size() == pigs
                    && window.tabsForTests().contains("Ability System");
        });
        s.check("and the tab at the same place carried on in place rather than being rebuilt", ctx -> {
            MovementComponent mover = clientMover(ctx, BODY);
            int now = window().tabIdentityForTests(BODY, mover.id());
            Integer before = ctx.get(TAB_BEFORE);
            ctx.log("before " + before + " now " + now);
            return before != null && before != 0 && before == now;
        });
        s.step("show the pig's ability system", ctx -> {
            AbilitySystemComponent system = clientSystem(ctx, BODY);
            window().showForTests(BODY, system.id());
        });
        s.timeoutMs(20_000).waitUntil("which reads the pig's system — not the player's buff", ctx -> {
            AbilitySystemComponent system = clientSystem(ctx, BODY);
            window().refreshForTests();
            String text = window().tabTextForTests(BODY, system.id());
            ctx.log(text);
            return text.contains("server reading") && !text.contains("debug_scenario_buff");
        });

        s.step("follow the crosshair again", ctx -> window().setFollowForTests(true));
        s.check("looking at nothing, it is back on you with a tab per component", ctx -> {
            DebuggerWindow window = window();
            window.refreshForTests();
            return window.targetForTests() == ctx.mc().player.getId() && tabsAreYourComponents(ctx);
        });

        aSectionThatThrows(s);

        s.step("close it", ctx -> DebuggerWindow.closeAll());
        s.settleMs(300);
        s.check("and it is gone", ctx -> DebuggerWindow.openDebuggers().isEmpty());
    }

    /**
     * ⭐ <b>A section that throws</b> is replaced by a line saying so — and is let go of as if its tab had
     * closed: told it went out of sight, then disposed. Replaced without that, a section that started
     * something when it came into sight (the blueprint's switches its instance's recording on) kept it going
     * for as long as the body lived. Another mod's debugger, added beside the shipped one: the shipped one
     * carries on.
     */
    private void aSectionThatThrows(ScenarioBuilder s) {
        s.step("another mod adds a debugger to the ability system whose section throws on its first update",
                ctx -> ComponentDebuggers.register(AbilitySystemComponent.class, THROWING));
        s.teardown("and takes it away again", ctx -> ComponentDebuggers.removeForTests(AbilitySystemComponent.class, THROWING));
        s.step("reopen the window, so the tabs are built with it", ctx -> {
            THROWING_STATE.clear();
            DebuggerWindow.closeAll();
            ctx.require("it opened", DebuggerWindow.open());
        });
        s.step("show the body's ability system", ctx -> window().showForTests(BODY, clientSystem(ctx, BODY).id()));
        s.timeoutMs(5_000).waitUntil("its section came into sight, threw, and was let go of", ctx -> {
            window().refreshForTests();
            ctx.log("calls " + THROWING_STATE);
            return THROWING_STATE.containsAll(List.of("shown", "threw", "hidden", "disposed"));
        });
        s.check("⭐ told it went out of sight before it was disposed, once each", ctx ->
                THROWING_STATE.equals(List.of("shown", "threw", "hidden", "disposed")));
        s.check("its place says why, and the shipped section above it carries on", ctx -> {
            String text = window().tabTextForTests(BODY, clientSystem(ctx, BODY).id());
            ctx.log(text);
            return text.contains("this section failed to update") && text.contains("Attributes");
        });
    }

    /** What the throwing section was asked, in order. */
    private static final List<String> THROWING_STATE = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final ComponentDebugger<AbilitySystemComponent> THROWING = new ComponentDebugger<>() {
        @Override
        public String titleKey() {
            return "estest.debugger.throwing";
        }

        @Override
        public void describe(DebugContext<AbilitySystemComponent> context, List<DebugLine> into) {
        }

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

    /**
     * A tab for each of your components with a debugger — the body's and the wings' ability system and mover
     * among them. Counted off the bodies rather than written down: every debugger another component gains
     * would otherwise be a number to change here.
     */
    private static boolean tabsAreYourComponents(TestContext ctx) {
        int yours = DebugHierarchyNode.debuggableComponents(ctx.mc().player).size();
        return yours >= 4 && window().tabsForTests().size() == yours
                && clientComponents(ctx, AbilitySystemComponent.class).size() == 2
                && clientComponents(ctx, MovementComponent.class).size() == 2;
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

    /**
     * The client's copy of the ability system in the {@link #BODY} mount — of the subject the window is
     * on: the player, or the pig once it has been picked.
     */
    @Nullable
    private static AbilitySystemComponent clientSystem(TestContext ctx, String mount) {
        Entity subject = subject(ctx);
        PrefabInstance tree = subject == null ? null : ESEntityRuntime.instance(subject, mount);
        return tree == null ? null : tree.root().getComponentInChildren(AbilitySystemComponent.class);
    }

    @Nullable
    private static MovementComponent clientMover(TestContext ctx, String mount) {
        Entity subject = subject(ctx);
        PrefabInstance tree = subject == null ? null : ESEntityRuntime.instance(subject, mount);
        return tree == null ? null : tree.root().getComponentInChildren(MovementComponent.class);
    }

    /** Whoever the open window is on, else the player. */
    @Nullable
    private static Entity subject(TestContext ctx) {
        var windows = DebuggerWindow.openDebuggers();
        if (!windows.isEmpty() && windows.getFirst().targetForTests() != 0 && ctx.mc().level != null) {
            Entity target = ctx.mc().level.getEntity(windows.getFirst().targetForTests());
            if (target != null) {
                return target;
            }
        }
        return ctx.mc().player;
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
        ComponentReport readings = DebugReceiver.latest(ComponentAddress.of(clientOn(ctx, mount,
                AbilitySystemComponent.class)));
        return readings.get(AbilitySystemReading.INSTANCE);
    }

    private static MoverDebugSnapshot movers(TestContext ctx, String mount) {
        ComponentReport readings = DebugReceiver.latest(ComponentAddress.of(clientOn(ctx, mount,
                MovementComponent.class)));
        return readings.get(MoverReading.INSTANCE);
    }

    /** The Hierarchy row of one component, found the way a person would: unfolding from the body. */
    @Nullable
    private static DebugHierarchyNode find(DebugHierarchyNode from, @Nullable ESComponent component) {
        if (from.kind() == DebugHierarchyNode.Kind.COMPONENT) {
            return from.resolveComponent() == component ? from : null;
        }
        for (DebugHierarchyNode child : from.getChildren()) {
            DebugHierarchyNode found = find(child, component);
            if (found != null) {
                return found;
            }
        }
        return null;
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
