package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.debug.DebugPanels;
import com.lowdragmc.entitystudio.client.debug.DebugSection;
import com.lowdragmc.entitystudio.client.debug.DebuggerWindow;
import com.lowdragmc.entitystudio.client.prefab.HUDs;
import com.lowdragmc.entitystudio.client.prefab.WorldUIs;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.HUDComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.lowdraglib2.gui.holder.DebugScreen;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.debugger.UIDebugger;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * A HUD's and a World UI's debugger (doc 68 §17): LDLib2's UI debugger on the interface this machine built, in the
 * editor's Runtime pane and in {@code /es debugger}'s window. It follows the interface being built again, comes off
 * with its tab, passes between two tabs on one component, and the interface it is on is told the pointer is nowhere
 * (LDLib2 would otherwise hover it with a stale point of its own debug screen's).
 *
 * <p>Not here: the outline a hovered row draws on the HUD and on the World UI's picture is LDLib2's own drawing; nor
 * that a World UI set not to redraw is redrawn while debugged, without being run for it.
 */
@LDLRegisterClient(
        name = "es_ui_debugger",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class UIDebuggerScenario implements UIScenario {

    private static final String HUD_MOUNT = "ui_debugger_hud";
    private static final String HIDE_GUI = "es.ui_debugger.hide_gui";
    private static final String FIRST = "es.ui_debugger.first";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "ui", "debugger")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        s.step("register the test HUDs", ctx -> HUDScenario.register())
                .step("show the GUI", ctx -> {
                    ctx.put(HIDE_GUI, ctx.mc().options.hideGui);
                    ctx.mc().options.hideGui = false;
                })
                .teardown("hide the GUI again", ctx -> {
                    if (ctx.get(HIDE_GUI) instanceof Boolean hidden) {
                        ctx.mc().options.hideGui = hidden;
                    }
                })
                .teardown("close the debugger window", ctx -> DebuggerWindow.closeAll());
        WorldUIFixture.spawnSubject(s);
        WorldUIFixture.cleanUp(s);
        s.server(
                        "wear the HUDs too",
                        sc -> WorldUIFixture.run(
                                sc, "es mount @s " + HUD_MOUNT + " " + HUDScenario.PREFAB + " additive"))
                .teardownServer("take the HUDs off", sc -> WorldUIFixture.run(sc, "es unmount @s " + HUD_MOUNT))
                .timeoutMs(20_000)
                .waitUntil(
                        "the HUD and the villager's World UI are built here",
                        ctx -> hud(ctx) != null
                                && HUDs.liveInterface(hud(ctx)) != null
                                && WorldUIFixture.component(ctx) != null
                                && WorldUIs.liveInterface(WorldUIFixture.component(ctx)) != null);

        // ---- the editor's Runtime pane: the simulation's debugger
        EsUiTest.openEditor(s);
        s.step("open the HUD's tab in the Runtime pane", ctx -> open(EsUiTest.editor(ctx).runtime, hud(ctx)))
                .timeoutMs(5_000)
                .waitUntil(
                        "its section is LDLib2's debugger on the HUD's interface, switched on",
                        ctx -> isOn(EsUiTest.editor(ctx).runtime, hud(ctx), HUDs.liveInterface(hud(ctx))))
                // where LDLib2 would put the pointer instead: over the HUD's panel and inside the health bar's 64 by 20
                // canvas, so the old "no pointer" would hover something on both
                .step("park LDLib2's debug-screen pointer over both", ctx -> DebugScreen.REAL_MOUSE_POS.set(12, 12))
                .teardown("put LDLib2's debug-screen pointer back", ctx -> DebugScreen.REAL_MOUSE_POS.set(0, 0))
                .waitMs(200)
                .check(
                        "and the HUD it debugs, drawn since, is told the pointer is nowhere: nothing on it hovered",
                        ctx -> hud(ctx).isWidgetVisible()
                                && HUDs.liveInterface(hud(ctx)).getLastHoveredElement() == null)
                .step("hand the HUD another interface", ctx -> {
                    ctx.put(FIRST, HUDs.liveInterface(hud(ctx)));
                    hud(ctx).setWidget(HUDScenario.panel(0, 0, 20, 20, 0xFF00FF00));
                })
                .timeoutMs(5_000)
                .waitUntil(
                        "the debugger follows it to the new one, and the old one is switched off",
                        ctx -> HUDs.liveInterface(hud(ctx)) != ctx.get(FIRST)
                                && isOn(EsUiTest.editor(ctx).runtime, hud(ctx), HUDs.liveInterface(hud(ctx)))
                                && !ctx.<ModularUI>get(FIRST).isDebugMode())
                .step("give it its own back", ctx -> hud(ctx).setWidget(null))
                .step(
                        "open the World UI's tab too",
                        ctx -> open(EsUiTest.editor(ctx).runtime, WorldUIFixture.component(ctx)))
                .timeoutMs(5_000)
                .waitUntil("its section is the debugger on the World UI's interface", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    return isOn(EsUiTest.editor(ctx).runtime, ui, WorldUIs.liveInterface(ui));
                })
                .check(
                        "the HUD's tab, now behind it, has switched the HUD's interface off",
                        ctx -> !HUDs.liveInterface(hud(ctx)).isDebugMode())
                .waitMs(200)
                .check(
                        "nothing on the World UI, drawn since, hovered either",
                        ctx -> WorldUIFixture.component(ctx).isWidgetVisible()
                                && WorldUIs.liveInterface(WorldUIFixture.component(ctx))
                                                .getLastHoveredElement()
                                        == null);

        // ---- /es debugger's window, on the same HUD while the editor's tab shows it: one debugger per interface
        s.step(
                        "bring the HUD's tab in front again",
                        ctx -> EsUiTest.editor(ctx).runtime.showForTests(ComponentAddress.of(hud(ctx))))
                .timeoutMs(5_000)
                .waitUntil(
                        "the editor's tab has the HUD's debugger again",
                        ctx -> isOn(EsUiTest.editor(ctx).runtime, hud(ctx), HUDs.liveInterface(hud(ctx))));
        s.step("open the debugger window", ctx -> ctx.require("it opened", DebuggerWindow.open()))
                .step("open the HUD's tab there", ctx -> open(window().panels(), hud(ctx)))
                .timeoutMs(5_000)
                .waitUntil(
                        "the window's tab takes the HUD's debugger",
                        ctx -> isOn(window().panels(), hud(ctx), HUDs.liveInterface(hud(ctx)))
                                && debuggerIn(EsUiTest.editor(ctx).runtime, hud(ctx)) == null)
                .step("close the window", ctx -> DebuggerWindow.closeAll())
                .timeoutMs(5_000)
                .waitUntil(
                        "the editor's tab takes it back",
                        ctx -> isOn(EsUiTest.editor(ctx).runtime, hud(ctx), HUDs.liveInterface(hud(ctx))))
                .step("take the editor down", ctx -> ctx.mc().setScreen(null))
                .timeoutMs(5_000)
                .waitUntil("the editor gone, the HUD's interface is switched off", ctx -> {
                    ModularUI hudUi = HUDs.liveInterface(hud(ctx));
                    return ESEditor.current() == null && hudUi != null && !hudUi.isDebugMode();
                });
    }

    @Nullable
    private static HUDComponent hud(TestContext ctx) {
        PrefabInstance tree = ctx.mc().player == null ? null : ESEntityRuntime.instance(ctx.mc().player, HUD_MOUNT);
        return tree == null ? null : tree.root().getComponentInChildren(HUDComponent.class);
    }

    private static DebuggerWindow window() {
        return DebuggerWindow.openDebuggers().getFirst();
    }

    private static void open(DebugPanels panels, ESComponent component) {
        panels.openForTests(component);
        panels.showForTests(ComponentAddress.of(component));
    }

    /** Whether the component's tab holds the debugger of {@code modularUI}, and that is switched on. */
    private static boolean isOn(DebugPanels panels, ESComponent component, @Nullable ModularUI modularUI) {
        UIDebugger debugger = debuggerIn(panels, component);
        return modularUI != null && debugger != null && debugger.modularUI == modularUI && modularUI.isDebugMode();
    }

    @Nullable
    private static UIDebugger debuggerIn(DebugPanels panels, ESComponent component) {
        List<DebugSection> sections = panels.sectionsForTests(ComponentAddress.of(component));
        for (DebugSection section : sections) {
            UIDebugger found = find(section.element());
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    @Nullable
    private static UIDebugger find(UIElement element) {
        if (element instanceof UIDebugger debugger) {
            return debugger;
        }
        for (UIElement child : element.getChildren()) {
            UIDebugger found = find(child);
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}
