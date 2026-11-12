package com.lowdragmc.entitystudio.gui.editor.team;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamAttitude;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamSettings;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamSettingsTables;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>The editable form of a {@link TeamSettings}</b> — what the team settings asset's tab edits (doc 52 §4.19.21): one
 * row a team — its tag, whether its members may hurt each other, what it is — and the attitudes between teams that are
 * not the default (the same team friendly, another hostile). Unreal has no page for this — its solver is C++ — so it is
 * drawn as the collision settings tab is, rows of fields.
 *
 * <p>Mutable, unlike the settings it becomes: the rows are edited in place and the settings are built on save
 * ({@link #toSettings}).
 */
public final class TeamSettingsDocument implements IConfigurable, InputAssetContainer.Written {

    /** Every field carries one of these — what a scenario finds them by. */
    public static final String TEAM_FIELD = "es_team_settings_team";

    public static final String FRIENDLY_FIRE_FIELD = "es_team_settings_friendly_fire";
    public static final String FROM_FIELD = "es_team_settings_from";
    public static final String TOWARDS_FIELD = "es_team_settings_towards";
    public static final String ATTITUDE_FIELD = "es_team_settings_attitude";

    /** One team. */
    public static final class TeamRow {
        public String team = "";
        public boolean friendlyFire;
        public String description = "";

        TeamRow copy() {
            TeamRow row = new TeamRow();
            row.team = team;
            row.friendlyFire = friendlyFire;
            row.description = description;
            return row;
        }
    }

    /** How one team takes another. */
    public static final class AttitudeRow {
        public String from = "";
        public String towards = "";
        public TeamAttitude attitude = TeamAttitude.FRIENDLY;
        public boolean bothWays = true;

        AttitudeRow copy() {
            AttitudeRow row = new AttitudeRow();
            row.from = from;
            row.towards = towards;
            row.attitude = attitude;
            row.bothWays = bothWays;
            return row;
        }
    }

    private final List<TeamRow> teams = new ArrayList<>();
    private final List<AttitudeRow> attitudes = new ArrayList<>();

    public TeamSettingsDocument() {}

    public static TeamSettingsDocument of(TeamSettings settings) {
        TeamSettingsDocument document = new TeamSettingsDocument();
        for (TeamSettings.TeamDef team : settings.teams()) {
            TeamRow row = new TeamRow();
            row.team = team.team().name();
            row.friendlyFire = team.friendlyFire();
            row.description = team.description();
            document.teams.add(row);
        }
        for (TeamSettings.AttitudeDef attitude : settings.attitudes()) {
            AttitudeRow row = new AttitudeRow();
            row.from = attitude.from().name();
            row.towards = attitude.towards().name();
            row.attitude = attitude.attitude();
            row.bothWays = attitude.bothWays();
            document.attitudes.add(row);
        }
        return document;
    }

    /** The settings these rows describe; a row naming no team is left out. */
    public TeamSettings toSettings() {
        List<TeamSettings.TeamDef> teamDefs = new ArrayList<>(teams.size());
        for (TeamRow row : teams) {
            if (!row.team.isBlank()) {
                teamDefs.add(new TeamSettings.TeamDef(GameplayTag.of(row.team), row.friendlyFire, row.description));
            }
        }
        List<TeamSettings.AttitudeDef> attitudeDefs = new ArrayList<>(attitudes.size());
        for (AttitudeRow row : attitudes) {
            if (!row.from.isBlank() && !row.towards.isBlank()) {
                attitudeDefs.add(new TeamSettings.AttitudeDef(
                        GameplayTag.of(row.from), GameplayTag.of(row.towards), row.attitude, row.bothWays));
            }
        }
        return new TeamSettings(teamDefs, attitudeDefs);
    }

    /**
     * The write has landed: the library is read again, whole, the way a start reads it — so a row deleted from this
     * table, which the write itself could only add around, is gone now rather than at the next start.
     */
    @Override
    public void markSaved() {
        TeamSettingsTables.reload();
    }

    public TeamSettingsDocument copy() {
        TeamSettingsDocument document = new TeamSettingsDocument();
        teams.forEach(row -> document.teams.add(row.copy()));
        attitudes.forEach(row -> document.attitudes.add(row.copy()));
        return document;
    }

    public List<TeamRow> teams() {
        return teams;
    }

    public List<AttitudeRow> attitudes() {
        return attitudes;
    }

    // ---- the tab ----

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        ArrayConfiguratorGroup<TeamRow> teamRows =
                new ArrayConfiguratorGroup<>("es.team_settings.teams", false, () -> teams, this::teamRow, true);
        teamRows.setAddDefault(TeamRow::new);
        teamRows.setCanAdd(true);
        teamRows.setCanRemove(true);
        teamRows.setCanReorder(true);
        teamRows.setOnUpdate(list -> {
            teams.clear();
            teams.addAll(list);
        });
        teamRows.setTips("es.team_settings.teams.tips");
        teamRows.addButton.setId("es_team_settings_team_add");
        teamRows.removeButton.setId("es_team_settings_team_remove");
        father.addConfigurators(teamRows);

        ArrayConfiguratorGroup<AttitudeRow> attitudeRows = new ArrayConfiguratorGroup<>(
                "es.team_settings.attitudes", false, () -> attitudes, this::attitudeRow, true);
        attitudeRows.setAddDefault(AttitudeRow::new);
        attitudeRows.setCanAdd(true);
        attitudeRows.setCanRemove(true);
        attitudeRows.setCanReorder(true);
        attitudeRows.setOnUpdate(list -> {
            attitudes.clear();
            attitudes.addAll(list);
        });
        attitudeRows.setTips("es.team_settings.attitudes.tips");
        attitudeRows.addButton.setId("es_team_settings_attitude_add");
        attitudeRows.removeButton.setId("es_team_settings_attitude_remove");
        father.addConfigurators(attitudeRows);
    }

    private Configurator teamRow(Supplier<TeamRow> get, Consumer<TeamRow> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.addConfigurators(tagField("es.team_settings.team", TEAM_FIELD, () -> get.get().team, name -> {
            get.get().team = name;
            set.accept(get.get());
        }));
        BooleanConfigurator friendlyFire = new BooleanConfigurator(
                "es.team_settings.friendly_fire",
                () -> get.get().friendlyFire,
                value -> {
                    get.get().friendlyFire = value;
                    set.accept(get.get());
                },
                false,
                true);
        friendlyFire.setTips("es.team_settings.friendly_fire.tips");
        // on the box itself, which is what a click switches
        friendlyFire.toggle.toggleButton.setId(FRIENDLY_FIRE_FIELD);
        row.addConfigurators(friendlyFire);
        row.addConfigurators(new StringConfigurator(
                        "es.team_settings.description",
                        () -> get.get().description,
                        text -> {
                            get.get().description = text == null ? "" : text;
                            set.accept(get.get());
                        },
                        "",
                        true)
                .setTips("es.team_settings.description.tips"));
        return row;
    }

    private Configurator attitudeRow(Supplier<AttitudeRow> get, Consumer<AttitudeRow> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.addConfigurators(tagField("es.team_settings.from", FROM_FIELD, () -> get.get().from, name -> {
            get.get().from = name;
            set.accept(get.get());
        }));
        row.addConfigurators(tagField("es.team_settings.towards", TOWARDS_FIELD, () -> get.get().towards, name -> {
            get.get().towards = name;
            set.accept(get.get());
        }));
        SelectorConfigurator<TeamAttitude> attitude = new SelectorConfigurator<>(
                "es.team_settings.attitude",
                () -> get.get().attitude,
                value -> {
                    get.get().attitude = value == null ? TeamAttitude.NEUTRAL : value;
                    set.accept(get.get());
                },
                TeamAttitude.FRIENDLY,
                true,
                List.of(TeamAttitude.values()),
                value -> "es.team_attitude." + value.name().toLowerCase(Locale.ROOT));
        attitude.setTips("es.team_settings.attitude.tips");
        attitude.setId(ATTITUDE_FIELD);
        row.addConfigurators(attitude);
        row.addConfigurators(new BooleanConfigurator(
                        "es.team_settings.both_ways",
                        () -> get.get().bothWays,
                        value -> {
                            get.get().bothWays = value;
                            set.accept(get.get());
                        },
                        true,
                        true)
                .setTips("es.team_settings.both_ways.tips"));
        return row;
    }

    /** A team's tag, picked from the declared ones as every tag field is. */
    private static GameplayTagConfigurator tagField(
            String name, String id, Supplier<String> get, Consumer<String> set) {
        GameplayTagConfigurator field =
                new GameplayTagConfigurator(name, get, value -> set.accept(value == null ? "" : value), true);
        field.setTips(name + ".tips");
        field.setId(id);
        return field;
    }
}
