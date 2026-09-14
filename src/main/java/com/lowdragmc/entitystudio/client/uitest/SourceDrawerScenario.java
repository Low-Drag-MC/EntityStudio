package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

import java.util.List;

/**
 * The source model panel's expandable sub-resources — the layout nothing else covers.
 *
 * <p>Clicks are synthesized at coordinates rather than through {@code #id} selectors, because a
 * selector does not resolve for these cells — see {@link EsUiTest#resourceGrid}.
 *
 * <p><b>What this does not check.</b> The assertion counts sub-tiles anywhere under the grid, which
 * would also pass if they were nested back inside the cell; it catches "expanding does nothing",
 * not "expanding lays them out wrong". The layout is the screenshot's job. The shared selection
 * has no assertion at all yet.
 */
@LDLRegisterClient(name = "es_source_drawer", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SourceDrawerScenario implements UIScenario {

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "resource").guiScale(2).scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);

        s.settleMs(800)
                .step("show the source models",
                        ctx -> EsUiTest.openResourceType(ctx, SourceModelResource.INSTANCE))
                .settleMs(500)
                .check("the grid has the sources in it", ctx -> {
                    UIElement grid = EsUiTest.resourceGrid(ctx, SourceModelResource.INSTANCE);
                    int toggles = grid == null ? 0
                            : EsUiTest.descendantsWithIdPrefix(grid, "es_expand_").size();
                    ctx.log("expandable sources = " + toggles);
                    return toggles > 0;
                })
                .step("expand every source", ctx -> {
                    UIElement grid = EsUiTest.resourceGrid(ctx, SourceModelResource.INSTANCE);
                    List<UIElement> toggles = EsUiTest.descendantsWithIdPrefix(grid, "es_expand_");
                    for (UIElement toggle : toggles) {
                        float x = toggle.getPositionX() + toggle.getSizeWidth() / 2f;
                        float y = toggle.getPositionY() + toggle.getSizeHeight() / 2f;
                        ctx.input().mouseDown(x, y, 0);
                        ctx.input().mouseUp(x, y, 0);
                    }
                })
                .settleMs(800)
                .check("the sub-resources are in the grid now", ctx -> {
                    UIElement grid = EsUiTest.resourceGrid(ctx, SourceModelResource.INSTANCE);
                    int tiles = EsUiTest.descendantsWithIdPrefix(grid, "es_sub_").size();
                    ctx.log("sub-resource tiles = " + tiles);
                    return tiles > 0;
                })
                .screenshot("90_source_drawer_expanded");
    }
}
