package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

/**
 * The blueprint editor's shell: three panes, and an outliner whose rows each drive the inspector.
 *
 * <p>Screenshot-led. What the assertions can state is that the row was clickable and that something
 * landed in the inspector; whether the right thing landed there is a question for the captures.
 */
@LDLRegisterClient(name = "es_abp", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BlueprintOutlinerScenario implements UIScenario {

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "abp", "editor").guiScale(2);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(800).step("create and open a blueprint", EsFixtures::createAndOpenBlueprint)
                .waitUntil("the blueprint editor is open", ctx -> EsUiTest.blueprintView(ctx) != null);
        EsUiTest.collapseScene(s, EsUiTest::blueprintView);

        s.screenshot("10_abp_layout")
                .group("the outliner drives the inspector", g -> {
                    g.click(EsUiTest.row("basic_settings")).screenshot("11_abp_preview_settings");
                    g.click(EsUiTest.row("preview_values")).screenshot("12_abp_preview_values");
                    g.click(EsUiTest.row("event_graph")).screenshot("13_abp_event_graph");
                    g.click(EsUiTest.row("variables")).screenshot("14_abp_variables");
                })
                .teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }
}
