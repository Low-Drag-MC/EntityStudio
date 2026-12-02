package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.simulation.MountPreset;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PreMount;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.simulation.PreMounts;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.CameraType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * A prefab's Pre-mounts (doc 76 §9.20), set in their dialog from the root's Inspector row: entries added, each picked a
 * prefab and so worn as that prefab says, what does not hold said where it is, kept on the root only when confirmed,
 * as one step to undo. Then simulated: one that is not there is told over the editor.
 */
@LDLRegisterClient(
        name = "es_pre_mounts",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PreMountsScenario implements UIScenario {

    private static final String BODY = "es.pm_body";
    private static final String SUBJECT = "es.pm_subject";
    private static final String BEFORE = "es.pm_before";
    private static final String SIMULATED = "es.pm_simulated";
    private static final String CAMERA_BEFORE = "es.pm_camera";
    private static final String ROOT = "PreMountsSubject";
    private static final String NOWHERE = "estest:uitest_pre_mounts_nowhere";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "prefab", "inspector", "simulation")
                .guiScale(2)
                .scenarioTimeoutMs(150_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        // first, so the player is out of any sandbox before being put back where the scenario found them
        s.teardownServer("stop a simulation this left running", sc -> Simulations.stop(sc.player()));
        EsUiTest.restorePlayerOnTeardown(s);
        s.settleMs(800).step("a body worn as a skin, and a prefab to wear on it", ctx -> {
            ctx.put(CAMERA_BEFORE, ctx.mc().options.getCameraType());
            ESObject body = new ESObject("PreMountsBody");
            body.setWornAs(ESMountFlags.SKIN);
            ctx.put(BODY, EsFixtures.writePrefab("uitest_pre_mounts_body", body));
            ctx.put(SUBJECT, EsFixtures.writePrefab("uitest_pre_mounts_weapon", new ESObject(ROOT)));
            ESObject simulated = new ESObject("PreMountsSimulated");
            simulated.setPreMounts(List.of(
                    new PreMount(ESMount.BODY, bodyId(ctx), ESMountFlags.SKIN),
                    new PreMount("lost", NOWHERE, ESMountFlags.ADDITIVE)));
            simulated.setPreMountedAs("mainhand");
            ctx.put(SIMULATED, EsFixtures.writePrefab("uitest_pre_mounts_simulated", simulated));
        });
        s.step("open the one to wear", ctx -> {
                    var file = PrefabLoader.fileFor(ctx.get(SUBJECT));
                    ctx.put(BEFORE, Optional.ofNullable(EsUiTest.editor(ctx).prefabRoot()));
                    try {
                        EsUiTest.editor(ctx).loadProject(ESPrefabProject.TYPE.loadProjectFromFile(file), file);
                    } catch (Exception e) {
                        ctx.require("the prefab opened: " + e, false);
                    }
                })
                .settleMs(300);
        // with a document already open the editor asks whether to save it, or to open this one in a new editor: no,
        // here — answered whenever the question is up, as it may come a frame or two later
        s.timeoutMs(10_000).waitUntil("the prefab is in the editor", ctx -> {
            for (var button : ctx.query().select(".__reject-button__").list()) {
                var bounds = ElementBounds.of(button.element());
                ctx.input().moveTo(bounds.centerX(), bounds.centerY());
                ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            }
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            Optional<ESObject> before = ctx.get(BEFORE);
            return root != null
                    && (before == null || before.isEmpty() || before.get() != root)
                    && ROOT.equals(root.name())
                    && ctx.query().type(Dialog.class).count() == 0;
        });
        s.step("select the root", ctx -> EsUiTest.prefab(ctx)
                .hierarchyView
                .select(EsUiTest.editor(ctx).prefabRoot()));
        s.timeoutMs(5_000)
                .waitUntil(
                        "its row says none, nothing to skip",
                        ctx -> text(ctx, "es_own_pre_mounts_summary")
                                        .equals(Component.translatable("es.prefab.pre_mounts.none")
                                                .getString())
                                && !one(ctx, "es_own_pre_mounts_skipped").isDisplayed());

        // ⚠️ a Button acts on the press, and what it opens, closes or moves is under the release by then — so the press
        // and the release are made by hand; the builder's click refuses a release that lands elsewhere
        s.step("press Edit", ctx -> press(ctx, "#es_own_pre_mounts_edit"));
        s.timeoutMs(3_000).waitUntil("the dialog is up", ctx -> one(ctx, "es_pre_mounts_dialog") != null);
        s.typeInto("#es_pre_mounts_own_id_field", "mainhand");
        s.step("press +", ctx -> press(ctx, "#es_pre_mounts_add"));
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ one entry, on the body, saying it has no prefab",
                        ctx -> idFields(ctx).size() == 1
                                && ESMount.BODY.equals(idFields(ctx).getFirst().getValue())
                                && problem(ctx, 0).equals(said("es.pre_mounts.problem.no_prefab")));
        s.step("pick the body", ctx -> prefabRow(ctx, 0).searchComponent.setSelected(bodyId(ctx), true));
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ worn as the body says it is, and nothing said",
                        ctx -> preset(ctx, 0) == MountPreset.SKIN
                                && problem(ctx, 0).isEmpty());
        s.step("press + again", ctx -> press(ctx, "#es_pre_mounts_add"));
        s.timeoutMs(3_000)
                .waitUntil(
                        "a second, with no id while the body's is taken",
                        ctx -> idFields(ctx).size() == 2
                                && idFields(ctx).get(1).getValue().isEmpty());
        s.step("pick the prefab itself for it", ctx -> prefabRow(ctx, 1)
                .searchComponent
                .setSelected(ctx.<ResourceLocation>get(SUBJECT).toString(), true));
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ said not to be worn under itself; the first still fine, the own id too",
                        ctx -> problem(ctx, 1).equals(said("es.pre_mounts.problem.itself"))
                                && problem(ctx, 0).isEmpty()
                                && !one(ctx, "es_pre_mounts_own_problem").isDisplayed())
                .check("each entry's header says what it is", ctx -> headers(ctx)
                        .equals(List.of(
                                "1. " + bodyId(ctx) + "@" + ESMount.BODY,
                                "2. " + ctx.<ResourceLocation>get(SUBJECT) + "@?")))
                .check("⭐ each entry's switches folded under the preset", ctx -> {
                    var switches = ctx.query().select("#es_pre_mount_switches").list();
                    return switches.size() == 2
                            && switches.stream()
                                    .allMatch(found -> found.element() instanceof ConfiguratorGroup group
                                            && group.isCollapse()
                                            && !group.configuratorContainer.isDisplayed()
                                            && group.getConfigurators().size() == 5);
                })
                .check("the first header whole, not cut where there is room", ctx -> {
                    Label header = header(idFields(ctx).getFirst());
                    float width = ElementBounds.of(header).width();
                    int text = ctx.mc().font.width(header.getText());
                    ctx.log("header " + width + " wide for text " + text);
                    return width >= text;
                })
                .check("the dialog inside the screen", ctx -> {
                    var dialog = ElementBounds.of(one(ctx, "es_pre_mounts_dialog"));
                    var screen = ElementBounds.of(EsUiTest.editor(ctx));
                    return dialog.x() >= screen.x()
                            && dialog.y() >= screen.y()
                            && dialog.right() <= screen.right()
                            && dialog.bottom() <= screen.bottom();
                })
                .screenshot("pm_01_dialog");

        s.step("confirm", ctx -> press(ctx, "#es_pre_mounts_confirm"));
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ kept on the root as set, the one that does not hold too",
                        ctx -> one(ctx, "es_pre_mounts_dialog") == null
                                && root(ctx).preMounts().equals(confirmed(ctx))
                                && "mainhand".equals(root(ctx).preMountedAs()))
                .waitUntil(
                        "⭐ the row says how many, and that one is skipped",
                        ctx -> text(ctx, "es_own_pre_mounts_summary")
                                        .equals(Component.translatable("es.prefab.pre_mounts.count", 2)
                                                .getString())
                                && one(ctx, "es_own_pre_mounts_skipped").isDisplayed()
                                && text(ctx, "es_own_pre_mounts_skipped")
                                        .equals(Component.translatable("es.prefab.pre_mounts.skipped", 1)
                                                .getString()))
                .check("⭐ hovered, the list and where this prefab goes", ctx -> tooltips(
                                ctx, "es_own_pre_mounts_summary")
                        .equals(List.of(
                                "1. " + bodyId(ctx) + " @ " + ESMount.BODY,
                                "2. " + ctx.<ResourceLocation>get(SUBJECT) + " @ ?",
                                Component.translatable("es.prefab.pre_mounts.as", "mainhand")
                                        .getString())))
                .check("and the count, which and why", ctx -> tooltips(ctx, "es_own_pre_mounts_skipped")
                        .equals(List.of(new PreMounts.Issue(
                                        1,
                                        PreMounts.Problem.ITSELF,
                                        ctx.<ResourceLocation>get(SUBJECT).toString())
                                .describe()
                                .getString())))
                .check("the count beside Edit, as wide as it reads, not under it", ctx -> {
                    Label skipped = (Label) one(ctx, "es_own_pre_mounts_skipped");
                    var count = ElementBounds.of(skipped);
                    var edit = ElementBounds.of(one(ctx, "es_own_pre_mounts_edit"));
                    return count.width() >= ctx.mc().font.width(skipped.getText()) && count.right() <= edit.x();
                })
                .screenshot("pm_02_inspector");

        s.step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo());
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ one step: none again",
                        ctx -> root(ctx).preMounts().isEmpty()
                                && root(ctx).preMountedAs().isEmpty()
                                && text(ctx, "es_own_pre_mounts_summary")
                                        .equals(Component.translatable("es.prefab.pre_mounts.none")
                                                .getString()));
        s.step("redo", ctx -> EsUiTest.editor(ctx).historyView.redo());
        s.timeoutMs(3_000)
                .waitUntil(
                        "back as confirmed",
                        ctx -> root(ctx).preMounts().equals(confirmed(ctx))
                                && "mainhand".equals(root(ctx).preMountedAs()));

        s.step("press Edit again", ctx -> press(ctx, "#es_own_pre_mounts_edit"));
        s.timeoutMs(3_000)
                .waitUntil(
                        "opened again on what is kept",
                        ctx -> one(ctx, "es_pre_mounts_dialog") != null
                                && idFields(ctx).size() == 2
                                && preset(ctx, 0) == MountPreset.SKIN
                                && ((TextField) one(ctx, "es_pre_mounts_own_id_field"))
                                        .getValue()
                                        .equals("mainhand"));
        s.typeInto("#es_pre_mounts_own_id_field", "offhand");
        // two entries are taller than the dialog: + is below them
        s.step("scroll to the end of the list", ctx -> ((ScrollerView) one(ctx, "es_pre_mounts_scroller"))
                .verticalScroller.setValue(1f, true));
        s.step("press + once more", ctx -> press(ctx, "#es_pre_mounts_add"));
        s.timeoutMs(3_000).waitUntil("a third added", ctx -> idFields(ctx).size() == 3);
        s.step("press Clear", ctx -> press(ctx, "#es_pre_mounts_clear"));
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ cleared: no entry, no own id",
                        ctx -> idFields(ctx).isEmpty()
                                && ((TextField) one(ctx, "es_pre_mounts_own_id_field"))
                                        .getValue()
                                        .isEmpty())
                .check(
                        "the prefab not touched before it is confirmed",
                        ctx -> root(ctx).preMounts().equals(confirmed(ctx)));
        s.step("cancel", ctx -> press(ctx, "#es_pre_mounts_cancel"));
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ cancelled, the prefab as it was",
                        ctx -> one(ctx, "es_pre_mounts_dialog") == null
                                && root(ctx).preMounts().equals(confirmed(ctx))
                                && "mainhand".equals(root(ctx).preMountedAs()));

        // the server finds one is not there only when the simulation starts: what the editor is told then
        s.step(
                "place, simulated, a prefab one of whose Pre-mounts is nowhere",
                ctx -> ClientSimulation.requestStart(
                        EsUiTest.editor(ctx), ctx.get(SIMULATED), SimulationMode.PLACE_PROP, SimulationStage.FLAT));
        s.timeoutMs(30_000).waitUntil("in the sandbox", PreMountsScenario::inSandbox);
        s.timeoutMs(10_000)
                .waitUntil("⭐ told over the editor which was left out, and why", ctx -> {
                    String line = new PreMounts.Issue(1, PreMounts.Problem.MISSING_PREFAB, NOWHERE)
                            .describe()
                            .getString();
                    return EsUiTest.editor(ctx).isOnScreen()
                            && ctx.query().type(Label.class).list().stream().anyMatch(found -> ((Label) found.element())
                                    .getText()
                                    .getString()
                                    .equals(line));
                })
                .screenshot("pm_03_told");
        s.step("close it", ctx -> press(ctx, ".__confirm-button__"));
        s.timeoutMs(3_000)
                .waitUntil("closed", ctx -> ctx.query().type(Dialog.class).count() == 0);
        s.step("stop", ctx -> ClientSimulation.requestStop(EsUiTest.editor(ctx)));
        s.timeoutMs(30_000).waitUntil("home", ctx -> !inSandbox(ctx));

        s.teardown(
                "close any dialog left",
                ctx -> ctx.query().type(Dialog.class).list().forEach(found -> ((Dialog) found.element()).close()));
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("put the perspective back", ctx -> {
            CameraType camera = ctx.get(CAMERA_BEFORE);
            if (camera != null) {
                ctx.mc().options.setCameraType(camera);
            }
        });
        s.teardown("delete the prefabs this wrote", ctx -> {
            EsFixtures.deletePrefab(ctx, ctx.get(SUBJECT));
            EsFixtures.deletePrefab(ctx, ctx.get(BODY));
            EsFixtures.deletePrefab(ctx, ctx.get(SIMULATED));
        });
    }

    private static boolean inSandbox(TestContext ctx) {
        var player = ctx.mc().player;
        if (player == null) {
            return false;
        }
        ResourceKey<Level> key = player.level().dimension();
        return key.location().getNamespace().equals(EntityStudio.MODID)
                && key.location().getPath().startsWith("sim/");
    }

    private static void press(TestContext ctx, String selector) {
        for (var button : ctx.query().select(selector).list()) {
            var bounds = ElementBounds.of(button.element());
            ctx.input().moveTo(bounds.centerX(), bounds.centerY());
            ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
        }
    }

    private static List<PreMount> confirmed(TestContext ctx) {
        return List.of(
                new PreMount(ESMount.BODY, bodyId(ctx), ESMountFlags.SKIN),
                new PreMount("", ctx.<ResourceLocation>get(SUBJECT).toString(), ESMountFlags.ADDITIVE));
    }

    private static String bodyId(TestContext ctx) {
        return ctx.<ResourceLocation>get(BODY).toString();
    }

    private static ESObject root(TestContext ctx) {
        return EsUiTest.editor(ctx).prefabRoot();
    }

    /** The entries' headers, top to bottom. */
    private static List<String> headers(TestContext ctx) {
        return idFields(ctx).stream()
                .map(field -> header(field).getText().getString())
                .toList();
    }

    /** The header of the entry an id field is in: the group holding it. */
    private static Label header(TextField idField) {
        UIElement up = idField;
        while (!(up instanceof ConfiguratorGroup)) {
            up = up.getParent();
        }
        return ((ConfiguratorGroup) up).label;
    }

    private static List<TextField> idFields(TestContext ctx) {
        return ctx.query().select("#es_pre_mount_id_field").list().stream()
                .map(found -> (TextField) found.element())
                .toList();
    }

    @SuppressWarnings("unchecked")
    private static SearchComponentConfigurator<String> prefabRow(TestContext ctx, int index) {
        return (SearchComponentConfigurator<String>)
                ctx.query().select("#es_pre_mount_prefab").list().get(index).element();
    }

    @Nullable
    @SuppressWarnings("unchecked")
    private static MountPreset preset(TestContext ctx, int index) {
        var rows = ctx.query().select("#es_pre_mount_preset").list();
        return rows.size() <= index
                ? null
                : ((SelectorConfigurator<MountPreset>) rows.get(index).element()).getValue();
    }

    /** What an entry's problem line says, or nothing when it is hidden. */
    private static String problem(TestContext ctx, int index) {
        var lines = ctx.query().select("#es_pre_mount_problem").list();
        if (lines.size() <= index || !(lines.get(index).element() instanceof Label line) || !line.isDisplayed()) {
            return "";
        }
        return line.getText().getString();
    }

    private static String said(String key) {
        return Component.translatable(key).getString();
    }

    private static String text(TestContext ctx, String id) {
        return one(ctx, id) instanceof Label label ? label.getText().getString() : "";
    }

    /** The lines shown hovering an element. */
    private static List<String> tooltips(TestContext ctx, String id) {
        UIElement element = one(ctx, id);
        var tooltips = element == null ? null : element.getStyle().tooltips();
        return tooltips == null
                ? List.of()
                : Arrays.stream(tooltips.tooltips()).map(Component::getString).toList();
    }

    @Nullable
    private static UIElement one(TestContext ctx, String id) {
        var found = ctx.query().select("#" + id).list();
        return found.isEmpty() ? null : found.getFirst().element();
    }
}
