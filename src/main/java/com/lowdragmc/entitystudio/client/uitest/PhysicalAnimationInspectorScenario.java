package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.runtime.physics.PhysicalAnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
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
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A physical animation component's Pose Source row</b> (doc 56 §20.11): the component on a body pulls the cape's pose
 * source, dragged into its row — the row shows it, and the component resolves to it.
 */
@LDLRegisterClient(
        name = "es_physical_animation_inspector",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PhysicalAnimationInspectorScenario implements UIScenario {

    private static final String PREFAB = "es.physical_animation_inspector.prefab";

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
        s.step("write a body whose physical animation pulls its cape's pose source", ctx -> {
            ESObject body = new ESObject("Body");
            body.addComponent(new AnimationComponent());
            ESObject cape = new ESObject("Cape");
            body.addChild(cape);
            AnimationComponent capeRig = cape.addComponent(new AnimationComponent());
            PhysicalAnimationComponent pull = body.addComponent(new PhysicalAnimationComponent());
            pull.setPoseSourceRef(new ESComponentRef(capeRig));
            ctx.put(PREFAB, EsFixtures.writePrefab("uitest_physical_animation_inspector", body));
        });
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
            if (component(ctx) == null) {
                ctx.repeat("the prefab to come in");
            }
        });
        s.waitUntil(
                        "the prefab in the editor",
                        ctx -> component(ctx) != null
                                && ctx.query().type(Dialog.class).count() == 0)
                .step("select the body", ctx -> EsUiTest.prefab(ctx)
                        .hierarchyView
                        .select(EsUiTest.editor(ctx).prefabRoot()))
                .waitUntil(
                        "its physical animation shown",
                        ctx -> ctx.exists("#es_component_icon_" + PhysicalAnimationComponent.TYPE))
                .check("it pulls the cape's pose source", ctx -> {
                    ESObject cape =
                            EsUiTest.editor(ctx).prefabRoot().childObjects().getFirst();
                    return component(ctx).poseSource() == cape.getComponent(AnimationComponent.class);
                })
                // folded as it opens: its bar unfolds it (a settle waits after its own step)
                .settleMs(400)
                .step("unfold it", ctx -> {
                    var bounds = ElementBounds.of(ctx.el("#es_component_icon_" + PhysicalAnimationComponent.TYPE)
                            .element());
                    ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                })
                .screenshot("physical_animation_inspector_01_pose_source");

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
    private static PhysicalAnimationComponent component(TestContext ctx) {
        ESObject root = EsUiTest.editor(ctx).prefabRoot();
        return root == null ? null : root.getComponent(PhysicalAnimationComponent.class);
    }
}
