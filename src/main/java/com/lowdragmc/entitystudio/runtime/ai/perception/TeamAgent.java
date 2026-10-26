package com.lowdragmc.entitystudio.runtime.ai.perception;

import net.minecraft.world.entity.Entity;

/**
 * <b>Something on a team</b> — Unreal's {@code IGenericTeamAgentInterface} ({@code GenericTeamAgentInterface.h:81-97}),
 * carried by a component on a body: the {@code ai_controller} is one, as Unreal's {@code AAIController} is. A body is on
 * the team of the first active agent in its trees; a body with none is on no team, and every other side takes it as
 * neutral ({@link Teams#attitude}).
 *
 * <p>Unreal casts the actor itself, so a pawn is no agent unless its class says so and its AI controller's team does not
 * reach it; a body here is its components, and the controller on it is what answers for it.
 */
public interface TeamAgent {

    /** No team — Unreal's {@code FGenericTeamId::NoTeam}, 255. Not special to the default solver: two of it are one team. */
    int NO_TEAM = 255;

    /** Its team, 0 to 254, or {@link #NO_TEAM}. */
    int teamId();

    /** Moves it to team {@code teamId} — Unreal's {@code SetGenericTeamId}, which does nothing unless an agent says. */
    default void setGenericTeamId(int teamId) {
    }

    /**
     * How it takes {@code other} — Unreal's {@code GetTeamAttitudeTowards}: by {@link Teams#solve} between the two teams
     * when {@code other} is on one (an agent's, or one it was put on — {@link Teams#hasTeam}), neutral when it is not.
     */
    default TeamAttitude attitudeTowards(Entity other) {
        return Teams.hasTeam(other) ? Teams.solve(teamId(), Teams.teamOf(other)) : TeamAttitude.NEUTRAL;
    }
}
