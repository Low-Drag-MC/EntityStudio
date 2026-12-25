package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentDescriptions;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.movement.TemporaryMoverComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * A component with no Inspector rows of its own shows a line saying what it does and where it is set up, rather than
 * an empty group that reads as a broken one.
 */
@LDLRegisterClient(
        name = "es_component_notes",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ComponentNotesScenario implements UIScenario {

    private static final String PREFAB = "es.cn_prefab";
    private static final String BEFORE = "es.cn_before";
    private static final String ROOT = "ComponentNotesSubject";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "prefab", "inspector")
                .guiScale(2)
                .scenarioTimeoutMs(90_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.check("every kind with no rows of its own has a line to show in their place", ctx -> {
            List<String> empty = new ArrayList<>();
            List<String> unexplained = new ArrayList<>();
            for (ESComponentType type : ESComponents.all()) {
                if (type.id().startsWith("estest:")) {
                    continue; // a game test's own: in every development client, never in an Inspector
                }
                ESComponent probe = ESComponents.create(type.id());
                if (probe == null) {
                    continue;
                }
                ConfiguratorGroup group = new ConfiguratorGroup(type.id());
                try {
                    new ESObject("probe").addComponent(probe);
                    probe.buildConfigurator(group);
                } catch (RuntimeException e) {
                    ctx.log(type.id() + " builds no Inspector outside an editor: " + e);
                    continue;
                }
                if (group.getConfigurators().isEmpty()) {
                    empty.add(type.id());
                    if (ComponentDescriptions.noRowsNote(type) == null) {
                        unexplained.add(type.id());
                    }
                }
            }
            ctx.log("no rows of their own: " + empty + "; with no line: " + unexplained);
            return unexplained.isEmpty()
                    && empty.containsAll(List.of(
                            MotionWarpingComponent.TYPE, ControllerComponent.TYPE, TemporaryMoverComponent.TYPE));
        });

        EsUiTest.openEditorWithProject(s);
        s.settleMs(800).step("a prefab whose root has Motion Warping and a Controller", ctx -> {
            ESObject root = new ESObject(ROOT);
            root.addComponent(new MotionWarpingComponent());
            root.addComponent(new ControllerComponent());
            ctx.put(PREFAB, EsFixtures.writePrefab("uitest_component_notes", root));
        });
        s.step("open it", ctx -> {
                    var file = PrefabLoader.fileFor(ctx.get(PREFAB));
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
                        "its two groups are in the Inspector",
                        ctx -> one(ctx, label(MotionWarpingComponent.TYPE)) != null
                                && one(ctx, label(ControllerComponent.TYPE)) != null);
        s.click("#" + label(MotionWarpingComponent.TYPE));
        s.click("#" + label(ControllerComponent.TYPE));
        s.timeoutMs(3_000)
                .waitUntil(
                        "each opens on its line, saying what it does and where it is set up",
                        ctx -> says(ctx, MotionWarpingComponent.TYPE) && says(ctx, ControllerComponent.TYPE))
                .screenshot("cn_01_notes");

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("delete the prefab this wrote", ctx -> EsFixtures.deletePrefab(ctx, ctx.get(PREFAB)));
    }

    private static String label(String type) {
        return "es_component_label_" + type;
    }

    /** The line is shown, whole, and is the kind's summary. */
    private static boolean says(TestContext ctx, String type) {
        if (!(one(ctx, "es_component_note_" + type) instanceof Configurator note) || !note.isDisplayed()) {
            return false;
        }
        String shown = note.getLabel().getString();
        String summary =
                Component.translatable("es.component." + type + ".tooltip").getString();
        float height = ElementBounds.of(note.label).height();
        ctx.log(type + ": '" + shown + "', " + height + " high");
        // wrapped onto more than one line rather than cut off at the panel's edge
        return shown.equals(summary) && height > 16f;
    }

    @Nullable
    private static UIElement one(TestContext ctx, String id) {
        var found = ctx.query().select("#" + id).list();
        return found.isEmpty() ? null : found.getFirst().element();
    }
}
