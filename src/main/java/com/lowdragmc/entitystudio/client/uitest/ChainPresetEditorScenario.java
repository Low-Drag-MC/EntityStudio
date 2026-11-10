package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.gui.editor.physics.ChainPreset;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodySimulation;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.ChainPresetResource;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinPath;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

import java.io.File;

/**
 * <b>A chain preset is an asset of its own</b> (doc 56 §26): a built-in opens to be looked at, its test rope drawn and
 * shaken though nothing else in the tab takes a click; one made with Add opens to be edited, a change marks it unsaved,
 * Save writes it.
 */
@LDLRegisterClient(name = "es_chain_preset_editor", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ChainPresetEditorScenario implements UIScenario {

    private static final String NAME = "UiTestChainPreset";
    private static final String PATH = "chain_preset_path";
    private static final String REST = "chain_preset_rest_width";
    private static final String WORLDS = "chain_preset_worlds";
    /** The rope's simulated links' colour */
    private static final int ROPE = 0xFFFFA040;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "physics").guiScale(2).scenarioTimeoutMs(120_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600).step("open the built-in Long Hair, through its own provider", ChainPresetEditorScenario::openBuiltin)
                .awaitElement("#es_chain_preset_preview")
                .timeoutMs(15_000).waitUntil("its test rope is drawn", ctx ->
                        EsUiTest.countPixels(ctx.el("#es_chain_preset_preview").element(), ROPE, 24) > 40)
                .check("read only: no Save", ctx -> !ctx.el("#es_input_save").element().isActive())
                .screenshot("chain_preset_01_builtin")
                .step("how wide it hangs at rest", ctx -> ctx.put(REST, ropeWidth(ctx)));
        EsUiTest.clickPoint(s, "Shake", EsUiTest.at("#es_chain_preset_shake"));
        s.timeoutMs(5_000).waitUntil("the rope swings out: a read-only tab still lets it be tried", ctx ->
                        ropeWidth(ctx) > ctx.<Integer>get(REST) + 20)
                .screenshot("chain_preset_02_shaken");
        EsUiTest.clickPoint(s, "Reset", EsUiTest.at("#es_chain_preset_reset"));
        s.timeoutMs(3_000).waitUntil("hanging straight again", ctx -> ropeWidth(ctx) <= ctx.<Integer>get(REST) + 6)
                .step("count the physics worlds held", ctx -> ctx.put(WORLDS, RigidBodySimulation.liveWorlds()))
                .step("its tab closed: nothing in it was changed", ctx -> {
                    var element = ctx.el("#es_chain_preset_preview").element();
                    while (element != null && !(element instanceof com.lowdragmc.lowdraglib2.editor.ui.View)) {
                        element = element.getParent();
                    }
                    if (element != null) {
                        element.removeSelf();
                    }
                })
                .waitUntil("gone, and its rope's physics world let go", ctx -> !ctx.exists("#es_chain_preset_preview")
                        && RigidBodySimulation.liveWorlds() < ctx.<Integer>get(WORLDS));

        s.step("Add a preset, and open it", ctx -> ctx.put(PATH,
                        EsUiTest.addAndOpen(ctx, ChainPresetResource.INSTANCE, NAME, new ChainPreset())))
                .awaitElement("#es_physics_physicschain_thickness_preset")
                .check("nothing changed yet: nothing to save", ctx -> !ctx.el("#es_input_save").element().isActive())
                .step("Thickness 2", ctx -> {
                    NumberConfigurator row = (NumberConfigurator) ctx.el("#es_physics_physicschain_thickness_preset").element();
                    row.textField.setText("2", true);
                })
                .waitUntil("the tab knows it is unsaved", ctx -> ctx.el("#es_input_save").element().isActive())
                .check("a cone has no second swing", ctx -> !ctx.exists("#es_physics_physicschain_swing2_preset"))
                .step("Limit Shape: Ellipse", ctx -> {
                    @SuppressWarnings("unchecked")
                    var shape = (SelectorConfigurator<PhysicsChain.LimitShape>)
                            ctx.el("#es_physics_physicschain_limitShape_preset").element();
                    shape.selector.setSelected(PhysicsChain.LimitShape.ELLIPSE, true);
                })
                .waitUntil("the rows made again with it: the second swing there", ctx ->
                        ctx.exists("#es_physics_physicschain_swing2_preset"))
                .check("the rope still drawn under the new rows", ctx ->
                        ctx.exists("#es_chain_preset_preview"))
                .screenshot("chain_preset_03_edited");
        EsUiTest.clickPoint(s, "Save", EsUiTest.at("#es_input_save"));
        s.waitUntil("written: the library's preset is two thick", ctx -> {
            ChainPreset saved = ChainPresetResource.INSTANCE.getResourceInstance().getResource(ctx.<IResourcePath>get(PATH));
            return saved != null && saved.settings.thickness == 2 && saved.settings.limitShape == PhysicsChain.LimitShape.ELLIPSE;
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the scenario's preset back out", ctx -> {
            var presets = EsUiTest.fileProvider(ChainPresetResource.INSTANCE);
            IResourcePath path = ctx.get(PATH);
            if (presets != null && path != null) {
                if (presets.hasResource(path)) {
                    presets.removeResource(path);
                }
                File file = path instanceof FilePath files ? files.file : null;
                if (file != null && file.isFile()) {
                    file.delete();
                }
            }
        });
    }

    /** How far apart the rope's leftmost and rightmost pixels are: a rope swinging is wider than one hanging. */
    private static int ropeWidth(TestContext ctx) {
        int[][] rows = EsUiTest.pixelRows(ctx.el("#es_chain_preset_preview").element());
        int min = Integer.MAX_VALUE, max = -1;
        for (int[] row : rows) {
            for (int x = 0; x < row.length; x++) {
                int p = row[x];
                // ABGR
                if (Math.abs((p & 0xFF) - ((ROPE >> 16) & 0xFF)) <= 30 && Math.abs(((p >> 8) & 0xFF) - ((ROPE >> 8) & 0xFF)) <= 30
                        && Math.abs(((p >> 16) & 0xFF) - (ROPE & 0xFF)) <= 30) {
                    min = Math.min(min, x);
                    max = Math.max(max, x);
                }
            }
        }
        return max < 0 ? 0 : max - min;
    }

    /** ⚠️ A built-in is in the built-in provider: opened through the writable library's container, nothing opens. */
    private static void openBuiltin(TestContext ctx) {
        for (var entry : ChainPresetResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            if (entry.path() instanceof BuiltinPath
                    && com.lowdragmc.entitystudio.core.physics.ChainPresets.byId("long_hair").name().equals(entry.getResourceName())) {
                var container = ChainPresetResource.INSTANCE.createResourceProviderContainer(entry.provider());
                container.setEditor(EsUiTest.editor(ctx));
                container.editResource(entry.path());
                return;
            }
        }
        throw new IllegalStateException("no built-in long_hair preset");
    }
}
