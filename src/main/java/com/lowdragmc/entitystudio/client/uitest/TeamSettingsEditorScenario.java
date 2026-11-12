package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.TeamSettingsResource;
import com.lowdragmc.entitystudio.gui.editor.team.TeamSettingsDocument;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamAttitude;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamSettings;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamSettingsTables;
import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The team settings table is edited in a tab, and what it says is in force once saved</b> (doc 52 §4.19.21).
 *
 * <p>A table written into the project declares its team — its friendly fire answered at once; opened, it is a tab of
 * rows; a team's Friendly Fire switched in the tab, and an attitude row added, are in force the moment it is saved, and
 * not before. The tag picker in a row is the tag editor scenario's ({@code es_tag_editor}); the attitude row's two tags
 * are put in its document here.
 */
@LDLRegisterClient(
        name = "es_team_settings_editor",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class TeamSettingsEditorScenario implements UIScenario {

    private static final String TABLE_NAME = "ScenarioTeams";
    private static final String TABLE_PATH = "es.team_settings.table_path";
    private static final GameplayTag ALPHA = GameplayTag.of("team.scenario.alpha");
    private static final GameplayTag BETA = GameplayTag.of("team.scenario.beta");

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "teams")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(400).step("write a team settings table into the project", ctx -> {
            IResourceProvider<TeamSettingsDocument> tables = EsUiTest.fileProvider(TeamSettingsResource.INSTANCE);
            ctx.require("the project has a writable team settings library", tables != null);
            IResourcePath path = tables.createSubPath(TABLE_NAME);
            tables.addResource(
                    path,
                    TeamSettingsDocument.of(new TeamSettings(
                            List.of(new TeamSettings.TeamDef(ALPHA, false, "the scenario's team")), List.of())));
            ctx.put(TABLE_PATH, path);
        });

        s.group("a team settings table opens in its own editor", g -> g.check(
                        "written, its team is declared: friendly fire off, an ordinary hostile to another",
                        ctx -> !Teams.isFriendlyFire(ALPHA) && Teams.getAttitude(ALPHA, BETA) == TeamAttitude.HOSTILE)
                .step(
                        "open it through the container's edit flow",
                        ctx -> EsUiTest.openByRef(
                                ctx,
                                TeamSettingsResource.INSTANCE,
                                ctx.<IResourcePath>get(TABLE_PATH).getPathWithType()))
                .settleMs(500)
                .check("an editor tab opened for it", ctx -> view(ctx) != null)
                .check(
                        "with its one team row",
                        ctx -> working(ctx).teams().size() == 1
                                && working(ctx).teams().getFirst().team.equals(ALPHA.name()))
                .check("and its tab is named after it", ctx -> {
                    String tab = EsUiTest.tabText(ctx, view(ctx));
                    ctx.log("tab: '" + tab + "'");
                    return tab.equals(TABLE_NAME);
                })
                .screenshot("99_team_settings_editor"));

        s.group("friendly fire and an attitude, in force once saved", g -> {
            EsUiTest.clickPoint(
                    g, "switch the team's Friendly Fire", EsUiTest.at("#" + TeamSettingsDocument.FRIENDLY_FIRE_FIELD));
            g.settleMs(300)
                    .check("the row says so", ctx -> working(ctx).teams().getFirst().friendlyFire)
                    .check("and the tab is dirty", ctx -> view(ctx).isDirty())
                    .check("while what is in force has not changed", ctx -> !Teams.isFriendlyFire(ALPHA));
            EsUiTest.clickPoint(g, "press the attitudes' +", EsUiTest.at("#es_team_settings_attitude_add"));
            g.settleMs(400)
                    .check(
                            "an attitude row appeared, friendly both ways",
                            ctx -> working(ctx).attitudes().size() == 1
                                    && working(ctx).attitudes().getFirst().attitude == TeamAttitude.FRIENDLY
                                    && working(ctx).attitudes().getFirst().bothWays)
                    .step("its two teams", ctx -> {
                        working(ctx).attitudes().getFirst().from = ALPHA.name();
                        working(ctx).attitudes().getFirst().towards = BETA.name();
                    })
                    .screenshot("99_team_settings_rows");
            EsUiTest.clickPoint(g, "press Save", EsUiTest.at("#es_input_save"));
            g.settleMs(600)
                    .check("the tab is clean", ctx -> !view(ctx).isDirty())
                    .check("⭐ friendly fire in force", ctx -> Teams.isFriendlyFire(ALPHA))
                    .check(
                            "⭐ and the attitude, both ways",
                            ctx -> Teams.getAttitude(ALPHA, BETA) == TeamAttitude.FRIENDLY
                                    && Teams.getAttitude(BETA, ALPHA) == TeamAttitude.FRIENDLY);
        });

        s.step("take the table away", ctx -> {
            IResourceProvider<TeamSettingsDocument> tables = EsUiTest.fileProvider(TeamSettingsResource.INSTANCE);
            if (tables != null) {
                tables.removeResource(ctx.get(TABLE_PATH));
            }
            TeamSettingsTables.reload();
        });
    }

    @Nullable
    private static InputAssetEditorView<?> view(TestContext ctx) {
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof InputAssetEditorView<?> tab && tab.working() instanceof TeamSettingsDocument) {
                return tab;
            }
        }
        return null;
    }

    private static TeamSettingsDocument working(TestContext ctx) {
        return (TeamSettingsDocument) view(ctx).working();
    }
}
