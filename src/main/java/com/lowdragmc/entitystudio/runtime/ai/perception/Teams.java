package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.function.BiFunction;

/**
 * <b>Teams and how they take each other</b> — Unreal's {@code FGenericTeamId} statics
 * ({@code GenericTeamAgentInterface.h:22-64}, {@code AIInterfaces.cpp:12-53}).
 *
 * <p>The solver is one for the whole game and can be swapped, as Unreal's {@code SetAttitudeSolver}: a mod with factions
 * puts its table here. Unreal's default, kept: two teams that differ are hostile, the same team is friendly — and
 * {@link TeamAgent#NO_TEAM} is not special, so two bodies on no team are one team.
 *
 * <p>Ours added (doc 50 §6.3, off unless the server says): where a side carries no team of its own, two bodies vanilla
 * calls allied — one scoreboard team, a pet and its owner — are friendly ({@code perception.vanillaAlliesAreFriendly}).
 */
public final class Teams {

    private static final BiFunction<Integer, Integer, TeamAttitude> DEFAULT_SOLVER =
            (a, b) -> a.equals(b) ? TeamAttitude.FRIENDLY : TeamAttitude.HOSTILE;
    private static volatile BiFunction<Integer, Integer, TeamAttitude> solver = DEFAULT_SOLVER;

    private Teams() {
    }

    /** How team {@code a} takes team {@code b} — Unreal's {@code FGenericTeamId::GetAttitude(TeamA, TeamB)}. */
    public static TeamAttitude solve(int a, int b) {
        TeamAttitude attitude = solver.apply(a, b);
        return attitude == null ? TeamAttitude.NEUTRAL : attitude;
    }

    /** Puts a solver of the game's own in place — Unreal's {@code SetAttitudeSolver}. */
    public static void setAttitudeSolver(BiFunction<Integer, Integer, TeamAttitude> solver) {
        Teams.solver = solver == null ? DEFAULT_SOLVER : solver;
    }

    /** Unreal's {@code ResetAttitudeSolver}: different teams hostile, one team friendly. */
    public static void resetAttitudeSolver() {
        solver = DEFAULT_SOLVER;
    }

    /** The agent answering for {@code entity}'s team: the first running one in its trees, or null. */
    @Nullable
    public static TeamAgent agentOf(@Nullable Entity entity) {
        return entity == null ? null : ESEntityRuntime.find(entity, TeamAgent.class);
    }

    /** {@code entity}'s team, or {@link TeamAgent#NO_TEAM} — Unreal's {@code FGenericTeamId::GetTeamIdentifier}. */
    public static int teamOf(@Nullable Entity entity) {
        TeamAgent agent = agentOf(entity);
        return agent == null ? TeamAgent.NO_TEAM : agent.teamId();
    }

    /**
     * <b>How {@code from} takes {@code towards}</b> — Unreal's {@code FGenericTeamId::GetAttitude(ActorA, ActorB)}: by
     * {@code from}'s agent, neutral when {@code from} is on no team; and, where the answer is neutral because a side
     * carries no team, friendly for two bodies vanilla calls allied when the server says so.
     */
    public static TeamAttitude attitude(@Nullable Entity from, @Nullable Entity towards) {
        if (from == null || towards == null) {
            return TeamAttitude.NEUTRAL;
        }
        TeamAgent mine = agentOf(from);
        TeamAttitude attitude = mine == null ? TeamAttitude.NEUTRAL : mine.attitudeTowards(towards);
        if (attitude == TeamAttitude.NEUTRAL && (mine == null || agentOf(towards) == null)
                && ESServerConfig.perceptionVanillaAlliesAreFriendly()
                && (from.isAlliedTo(towards) || towards.isAlliedTo(from))) {
            return TeamAttitude.FRIENDLY;
        }
        return attitude;
    }

    /**
     * Whether a sense whose three switches are these takes a body it takes as {@code attitude} — Unreal's
     * {@code FAISenseAffiliationFilter::ShouldSenseTeam}.
     */
    public static boolean detects(TeamAttitude attitude, boolean enemies, boolean neutrals, boolean friendlies) {
        return switch (attitude) {
            case HOSTILE -> enemies;
            case NEUTRAL -> neutrals;
            case FRIENDLY -> friendlies;
        };
    }
}
