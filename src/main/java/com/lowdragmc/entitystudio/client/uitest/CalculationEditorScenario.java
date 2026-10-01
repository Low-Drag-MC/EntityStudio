package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.calculation.CalculationDocument;
import com.lowdragmc.entitystudio.gui.editor.calculation.CalculationEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.CalculationResource;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A calculation's capture lists take a row.</b>
 *
 * <p>⚠️ Both lists' {@code +} added a row that the next frame took away again: the list re-reads its source every frame
 * and nothing wrote the row back into it. The settle after the press is the assertion — the row has to survive it, and
 * reach the document.
 */
@LDLRegisterClient(name = "es_calculation_editor", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class CalculationEditorScenario implements UIScenario {

    private static final String NAME = "ScenarioCalculation";
    private static final String PATH = "es.calculation.path";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "calculation")
                .guiScale(2).scenarioTimeoutMs(120_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(600).step("write a calculation and open it", ctx ->
                ctx.put(PATH, EsUiTest.addAndOpen(ctx, CalculationResource.INSTANCE, NAME,
                        new CalculationDocument().toPayload())));
        s.settleMs(400)
                .check("the calculation editor opened", ctx -> view(ctx) != null)
                .check("its tab is named after the asset", ctx -> {
                    String tab = EsUiTest.tabText(ctx, view(ctx));
                    ctx.log("tab: '" + tab + "'");
                    return tab.equals(NAME);
                })
                .check("capturing nothing yet", ctx -> view(ctx).document().toSettings().capture().isEmpty());

        s.click("#es_calculation_capture_add").settleMs(500);
        s.check("+ added a capture, and it stayed", ctx -> {
            int captures = view(ctx).document().toSettings().capture().size();
            ctx.log("captures: " + captures);
            return captures == 1;
        });
        s.click("#es_calculation_invalid_scoped_add").settleMs(500);
        s.check("and so does the scoped list's", ctx -> {
            int scoped = view(ctx).document().toSettings().invalidScopedModifiers().size();
            ctx.log("invalid scoped: " + scoped);
            return scoped == 1;
        });
        s.screenshot("10_captures_added");

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the calculation back out", ctx -> {
            var provider = EsUiTest.fileProvider(CalculationResource.INSTANCE);
            if (provider != null && ctx.get(PATH) instanceof IResourcePath path) {
                provider.removeResource(path);
            }
        });
    }

    @Nullable
    private static CalculationEditorView view(TestContext ctx) {
        var editor = EsUiTest.editor(ctx);
        if (editor == null) {
            return null;
        }
        for (var view : editor.rootWindow.getAllViews()) {
            if (view instanceof CalculationEditorView calculation) {
                return calculation;
            }
        }
        return null;
    }
}
