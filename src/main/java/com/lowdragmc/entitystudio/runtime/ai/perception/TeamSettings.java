package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;

import java.util.List;

/**
 * <b>A team settings table</b> — the {@code es_team_settings} asset (doc 52 §4.19.21): the teams a project names, each
 * with whether its members may hurt each other, and how teams take each other where that is not the default (the same
 * team friendly, another hostile).
 *
 * <p>Unreal keeps this in code — {@code FGenericTeamId::SetAttitudeSolver} with a function of the game's — and its team
 * is a number; ours is a gameplay tag ({@code team.ares}), readable, picked from the declared ones, and a table an
 * author or another mod writes rather than Java. A solver set from Java still replaces the whole answer
 * ({@link Teams#setAttitudeSolver}).
 *
 * @param teams     one row a team; a team with no row is an ordinary one — friendly fire off
 * @param attitudes how one team takes another, where not the default; a later row for the same pair wins
 */
public record TeamSettings(List<TeamDef> teams, List<AttitudeDef> attitudes) {

    public static final TeamSettings EMPTY = new TeamSettings(List.of(), List.of());

    public TeamSettings {
        teams = List.copyOf(teams);
        attitudes = List.copyOf(attitudes);
    }

    /**
     * One team.
     *
     * @param team         its tag
     * @param friendlyFire whether its members may hurt each other — a vanilla scoreboard team's friendly fire
     * @param description  what it is, for the editor
     */
    public record TeamDef(GameplayTag team, boolean friendlyFire, String description) {
        public TeamDef {
            team = team == null ? GameplayTag.NONE : team;
            description = description == null ? "" : description;
        }
    }

    /**
     * How {@code from} takes {@code towards} — and, {@code bothWays}, {@code towards} takes {@code from} the same way.
     * Unreal's solver may answer the two ways round differently; so may a row here.
     */
    public record AttitudeDef(GameplayTag from, GameplayTag towards, TeamAttitude attitude, boolean bothWays) {
        public AttitudeDef {
            from = from == null ? GameplayTag.NONE : from;
            towards = towards == null ? GameplayTag.NONE : towards;
            attitude = attitude == null ? TeamAttitude.NEUTRAL : attitude;
        }
    }
}
