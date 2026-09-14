package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

/**
 * Smoke: does the editor open and draw at all, with and without a project.
 *
 * <p>The cheapest thing in the suite and the first one to run when something is broken everywhere —
 * if this fails, nothing else in the suite is telling you anything you did not already know.
 */
@LDLRegisterClient(name = "es_shell", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class EditorShellScenario implements UIScenario {

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "smoke").guiScale(2).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditor(s);
        s.check("the editor is on screen", ctx -> EsUiTest.editor(ctx).getSizeWidth() > 0)
                .screenshot("01_editor_empty");

        EsUiTest.loadProject(s);
        s.check("the project's panes came up", ctx -> !EsUiTest.editor(ctx).rootWindow.getAllViews().isEmpty())
                .screenshot("02_editor_project")
                .teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }
}
