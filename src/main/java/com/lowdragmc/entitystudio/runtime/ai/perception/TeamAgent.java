package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import net.minecraft.world.entity.Entity;

/**
 * <b>Something on a team</b> — Unreal's {@code IGenericTeamAgentInterface} ({@code GenericTeamAgentInterface.h:81-97}),
 * carried by a component on a body: the {@code ai_controller} is one, as Unreal's {@code AAIController} is. A body is on
 * the team of the first active agent in its trees; a body with none is on whatever team it was put on
 * ({@link Teams#setTeam}), or on none, and every other side takes it as neutral ({@link Teams#attitude}).
 *
 * <p>Unreal casts the actor itself, so a pawn is no agent unless its class says so and its AI controller's team does not
 * reach it; a body here is its components, and the controller on it is what answers for it.
 *
 * <p>⚠️ An agent of a mod's own must not ask vanilla's {@code isAlliedTo} — nor {@link Teams#attitude} with the server's
 * vanilla-allies switch on — from {@link #attitudeTowards}: vanilla's question comes back here ({@code EntityMixin}), and
 * round it would go for ever.
 */
public interface TeamAgent {

    /** No team — Unreal's {@code FGenericTeamId::NoTeam}. Not special to the default solver: two of it are one team. */
    GameplayTag NO_TEAM = GameplayTag.NONE;

    /** Its team's tag, or {@link #NO_TEAM}. */
    GameplayTag team();

    /** Moves it to {@code team} — Unreal's {@code SetGenericTeamId}, which does nothing unless an agent says. */
    default void setTeam(GameplayTag team) {
    }

    /**
     * How it takes {@code other} — Unreal's {@code GetTeamAttitudeTowards}: by {@link Teams#solve} between the two teams
     * when {@code other} is on one (an agent's, or one it was put on — {@link Teams#hasTeam}), neutral when it is not.
     */
    default TeamAttitude attitudeTowards(Entity other) {
        return Teams.hasTeam(other) ? Teams.solve(team(), Teams.teamOf(other)) : TeamAttitude.NEUTRAL;
    }
}
