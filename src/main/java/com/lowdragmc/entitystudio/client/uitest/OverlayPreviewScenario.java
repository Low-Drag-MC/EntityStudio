package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
import com.lowdragmc.entitystudio.gui.editor.example.ComposableWeaponExample;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.player.PlayerAnimLayers;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.VanillaPlayerAnimUpdate;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * An overlay blueprint in its editor (doc 76): previewed on the main blueprint it names, the main one plays and the
 * document runs as its overlay, which is what the graphs debug; with no main blueprint named, the document plays by
 * itself.
 */
@LDLRegisterClient(
        name = "es_overlay_preview",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class OverlayPreviewScenario implements UIScenario {

    private static final String ASSET = "es_uitest_overlay_preview";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "animation", "player")
                .guiScale(2)
                .scenarioTimeoutMs(90_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditor(s);

        s.step(
                        "open the weapon example's stance, which names the built-in player's blueprint",
                        ctx -> EsUiTest.addAndOpen(
                                ctx,
                                AnimationBlueprintResource.INSTANCE,
                                ASSET,
                                AnimationBlueprintResource.INSTANCE.serializeBlueprint(
                                        ComposableWeaponExample.stance())))
                .timeoutMs(20_000)
                .waitUntil("⭐ the player's blueprint plays, the document linked over it", ctx -> {
                    ABPEditorView view = view(ctx);
                    AnimationBlueprintComponent driver = view == null ? null : view.previewDriver();
                    AnimGraphInstance main = driver == null ? null : driver.instance();
                    AnimGraphInstance document = view == null ? null : view.debugInstance();
                    return main != null
                            && document != null
                            && document != main
                            && PlayerModelAssets.BLUEPRINT.equals(driver.blueprintRef())
                            && main.linkedImplementation(PlayerAnimLayers.IDLE) == document;
                })
                .check(
                        "a layer it leaves empty stays the player's",
                        ctx -> view(ctx).previewDriver().instance().linkedImplementation(PlayerAnimLayers.JUMP_AIR)
                                == null)
                .check(
                        "⭐ its own variables are the ones its graphs read",
                        ctx -> view(ctx).debugInstance().paramIndex(VanillaPlayerAnimUpdate.SPEED) >= 0);

        s.step("name no main blueprint", ctx -> view(ctx).blueprint().setPreviewMainBlueprint(""))
                .timeoutMs(20_000)
                .waitUntil("⭐ the document plays by itself", ctx -> {
                    ABPEditorView view = view(ctx);
                    AnimationBlueprintComponent driver = view.previewDriver();
                    AnimGraphInstance main = driver == null ? null : driver.instance();
                    return main != null
                            && view.debugInstance() == main
                            && driver.linkedInstances().isEmpty();
                });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the blueprint back out of the library", ctx -> {
            var provider = EsUiTest.fileProvider(AnimationBlueprintResource.INSTANCE);
            if (provider == null) {
                return;
            }
            List<IResourcePath> doomed = new ArrayList<>();
            for (var entry : provider) {
                if (ASSET.equals(provider.getResourceName(entry.getKey()))) {
                    doomed.add(entry.getKey());
                }
            }
            doomed.forEach(provider::removeResource);
        });
    }

    @Nullable
    private static ABPEditorView view(TestContext ctx) {
        for (View view : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (view instanceof ABPEditorView abp) {
                return abp;
            }
        }
        return null;
    }
}
