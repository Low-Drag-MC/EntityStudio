package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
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
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A physics constraint's drives in the Inspector</b> (doc 56 §21.11.2): the example lid's hinge — its SLERP drive's
 * Position Drive ticked turns the drive on; its spring switched to physical units shows the stiffness row in place of the
 * frequency, and the spring is physical.
 */
@LDLRegisterClient(
        name = "es_physics_constraint_inspector",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PhysicsConstraintInspectorScenario implements UIScenario {

    private static final String PREFAB = "es.physics_constraint_inspector.prefab";
    private static final String SLERP = "#es_physics_constraint_slerp_drive";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "physics")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.step(
                "write the example's barrel with a lid",
                ctx -> ctx.put(
                        PREFAB,
                        EsFixtures.writePrefab(
                                "uitest_physics_constraint_inspector",
                                PhysicsAssetExample.lidCrate("ConstraintInspector"))));
        s.step("open the prefab", ctx -> {
                    var file = PrefabLoader.fileFor(ctx.get(PREFAB));
                    try {
                        EsUiTest.editor(ctx).loadProject(ESPrefabProject.TYPE.loadProjectFromFile(file), file);
                    } catch (Exception e) {
                        ctx.require("the prefab opened: " + e, false);
                    }
                })
                .settleMs(300);
        // the project open asks whether to save it first — "no", answered when it is asked, however late it comes
        s.step("not saving the open project, until the prefab is in", ctx -> {
            for (var button : ctx.query().select(".__reject-button__").list()) {
                var bounds = ElementBounds.of(button.element());
                ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            }
            if (hinge(ctx) == null) {
                ctx.repeat("the prefab to come in");
            }
        });
        s.waitUntil(
                        "the prefab in the editor",
                        ctx -> hinge(ctx) != null
                                && ctx.query().type(Dialog.class).count() == 0)
                .step("select the hinge", ctx -> EsUiTest.prefab(ctx)
                        .hierarchyView
                        .select(hinge(ctx).owner()))
                .waitUntil(
                        "its constraint shown",
                        ctx -> ctx.exists("#es_component_icon_" + PhysicsConstraintComponent.TYPE))
                // folded as it opens: its bar unfolds it (a settle waits after its own step)
                .settleMs(400)
                .step("unfold it", ctx -> {
                    var bounds = ElementBounds.of(ctx.el("#es_component_icon_" + PhysicsConstraintComponent.TYPE)
                            .element());
                    ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                })
                .waitUntil("the drives' groups in it", ctx -> ctx.exists(SLERP))
                .check("the SLERP drive is off, its spring in Hz", ctx -> {
                    var drive = hinge(ctx).profile().slerpDrive;
                    return !drive.positionDrive
                            && drive.spring.mode == SpringSetting.Mode.FREQUENCY
                            && rowNamed(ctx, NumberConfigurator.class, "es.physics.spring.frequency") != null;
                })
                .step("tick the SLERP drive's Position Drive", ctx -> {
                    BooleanConfigurator tick = rowNamed(ctx, BooleanConfigurator.class, "es.physics.drive.position");
                    ctx.require("the Position Drive row", tick != null);
                    tick.toggle.setOn(true, true);
                })
                .check("the drive is on", ctx -> hinge(ctx).profile().slerpDrive.positionDrive)
                .step("its spring to physical units", ctx -> {
                    var mode = rowOf(ctx, ConfiguratorSelectorConfigurator.class);
                    ctx.require("the spring's mode row", mode != null);
                    @SuppressWarnings("unchecked")
                    var selector = ((ConfiguratorSelectorConfigurator<SpringSetting.Mode>) mode).selector;
                    selector.setSelected(SpringSetting.Mode.PHYSICAL, true);
                })
                .waitUntil(
                        "the stiffness row in place of the frequency",
                        ctx -> rowNamed(ctx, NumberConfigurator.class, "es.physics.spring.stiffness") != null
                                && rowNamed(ctx, NumberConfigurator.class, "es.physics.spring.frequency") == null)
                .check(
                        "and the spring is physical",
                        ctx -> hinge(ctx).profile().slerpDrive.spring.mode == SpringSetting.Mode.PHYSICAL);

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("delete the prefab this wrote", ctx -> {
            ResourceLocation prefab = ctx.get(PREFAB);
            if (prefab != null) {
                File file = PrefabLoader.fileFor(prefab);
                if (file.isFile() && !file.delete()) {
                    ctx.log("could not delete " + file);
                }
            }
        });
    }

    @Nullable
    private static PhysicsConstraintComponent hinge(TestContext ctx) {
        ESObject root = EsUiTest.editor(ctx).prefabRoot();
        ESObject hinge = root == null ? null : root.findByName("Hinge");
        return hinge == null ? null : hinge.getComponent(PhysicsConstraintComponent.class);
    }

    /** The SLERP drive group's row of {@code type} whose label reads {@code key}'s text, or none. */
    @Nullable
    private static <T extends UIElement> T rowNamed(TestContext ctx, Class<T> type, String key) {
        String label = Component.translatable(key).getString();
        for (T row : rows(ctx, type)) {
            if (row instanceof Configurator configurator
                    && configurator.getLabel() != null
                    && label.equals(configurator.getLabel().getString())) {
                return row;
            }
        }
        return null;
    }

    @Nullable
    private static <T extends UIElement> T rowOf(TestContext ctx, Class<T> type) {
        List<T> found = rows(ctx, type);
        return found.isEmpty() ? null : found.getFirst();
    }

    private static <T extends UIElement> List<T> rows(TestContext ctx, Class<T> type) {
        List<T> out = new ArrayList<>();
        if (ctx.exists(SLERP)) {
            collect(ctx.el(SLERP).element(), type, out);
        }
        return out;
    }

    private static <T extends UIElement> void collect(UIElement root, Class<T> type, List<T> out) {
        for (UIElement child : root.getChildren()) {
            if (type.isInstance(child)) {
                out.add(type.cast(child));
            }
            collect(child, type, out);
        }
    }
}
