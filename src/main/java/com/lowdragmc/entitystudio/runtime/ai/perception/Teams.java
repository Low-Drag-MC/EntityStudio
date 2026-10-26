package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.atomic.AtomicLongArray;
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
 *
 * <h2>Any entity can be on a team (doc 52 §4.19.20)</h2>
 *
 * <p>Unreal's team is its agent's: an AI controller, a pawn whose class says so. A body here is answered for by the team
 * agent in its trees (its {@code ai_controller}); an entity with none — a vanilla mob somebody summoned, a player — is
 * put on a team by {@link #setGenericTeamId}, which keeps it on the entity itself ({@link ESAttachments#TEAM}). Putting
 * such an entity on {@link TeamAgent#NO_TEAM} takes it off teams altogether rather than making it an agent of the
 * no-team team: a summon let go of is nobody's, not every default AI's friend.
 *
 * <h2>Who may hurt whom</h2>
 *
 * <p>Unreal's engine has no answer; Lyra's is {@code ULyraTeamSubsystem::CanCauseDamage}, asked by its damage
 * execution: different teams may, the same team may not. {@link #canCauseDamage} is that much of it — Lyra's source is
 * not here to check the rest against. Ours past it: a side on no team may hurt and be hurt by anybody (an AI controller
 * left on its default is on no team, and those could not otherwise hurt each other), and a team whose members may hurt
 * each other ({@link #setFriendlyFire}, as a vanilla scoreboard team's friendly fire). The graph functions here are ours
 * too: Unreal's team calls are C++ only.
 */
@ScriptClass(category = "es_ai/es_team")
public final class Teams {

    private static final BiFunction<Integer, Integer, TeamAttitude> DEFAULT_SOLVER =
            (a, b) -> a.equals(b) ? TeamAttitude.FRIENDLY : TeamAttitude.HOSTILE;
    private static volatile BiFunction<Integer, Integer, TeamAttitude> solver = DEFAULT_SOLVER;

    /**
     * The teams whose members may hurt each other, a bit a team — the server's while it runs, and forgotten when it stops
     * ({@link #resetFriendlyFire}): a game that wants a team so says so when it starts, as it sets its solver. Sent to
     * every client as it changes ({@link TeamsNetwork}).
     */
    private static final AtomicLongArray FRIENDLY_FIRE = new AtomicLongArray((TeamAgent.NO_TEAM + 1 + 63) / 64);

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

    /** Whether {@code entity} is on a team at all: an agent answers for it, or it was put on one. */
    public static boolean hasTeam(@Nullable Entity entity) {
        return entity != null && (agentOf(entity) != null || entity.hasData(ESAttachments.TEAM));
    }

    /** {@code entity}'s team, or {@link TeamAgent#NO_TEAM} — Unreal's {@code FGenericTeamId::GetTeamIdentifier}. */
    public static int teamOf(@Nullable Entity entity) {
        if (entity == null) {
            return TeamAgent.NO_TEAM;
        }
        TeamAgent agent = agentOf(entity);
        if (agent != null) {
            return agent.teamId();
        }
        // ⚠️ asked before read: getData puts the default on an entity that had none
        return entity.hasData(ESAttachments.TEAM) ? entity.getData(ESAttachments.TEAM) : TeamAgent.NO_TEAM;
    }

    /**
     * <b>How {@code from} takes {@code towards}</b> — Unreal's {@code FGenericTeamId::GetAttitude(ActorA, ActorB)}: by
     * {@code from}'s agent, or by the two teams for an entity put on one; neutral when either is on no team; and, where
     * the answer is neutral because a side carries no team, friendly for two bodies vanilla calls allied when the server
     * says so.
     */
    public static TeamAttitude attitude(@Nullable Entity from, @Nullable Entity towards) {
        if (from == null || towards == null) {
            return TeamAttitude.NEUTRAL;
        }
        TeamAgent mine = agentOf(from);
        TeamAttitude attitude;
        if (mine != null) {
            attitude = mine.attitudeTowards(towards);
        } else if (from.hasData(ESAttachments.TEAM) && hasTeam(towards)) {
            attitude = solve(teamOf(from), teamOf(towards));
        } else {
            attitude = TeamAttitude.NEUTRAL;
        }
        if (attitude == TeamAttitude.NEUTRAL && (!hasTeam(from) || !hasTeam(towards))
                && ESServerConfig.perceptionVanillaAlliesAreFriendly()
                && (from.isAlliedTo(towards) || towards.isAlliedTo(from))) {
            return TeamAttitude.FRIENDLY;
        }
        return attitude;
    }

    /**
     * <b>Whether our teams make {@code towards} a friend of {@code from}</b>: both on a team, neither on
     * {@link TeamAgent#NO_TEAM}, and {@code from} takes it as friendly. What vanilla's own allies question answers yes to
     * as well ({@code EntityMixin}), so a vanilla mob neither picks a teammate as its target nor turns on one that hurt it.
     *
     * <p>⚠️ No team is nobody's side here, where Unreal's attitude has two of it friendly: an AI controller left on its
     * default would otherwise be every other default one's ally, and none of them could hurt another.
     */
    public static boolean friendsByTeam(@Nullable Entity from, @Nullable Entity towards) {
        if (from == null || towards == null || from == towards) {
            return false;
        }
        int mine = teamOf(from);
        int theirs = mine == TeamAgent.NO_TEAM ? TeamAgent.NO_TEAM : teamOf(towards);
        if (theirs == TeamAgent.NO_TEAM) {
            return false;
        }
        TeamAgent agent = agentOf(from);
        return (agent != null ? agent.attitudeTowards(towards) : solve(mine, theirs)) == TeamAttitude.FRIENDLY;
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

    // ---- friendly fire ----

    /** The server stopped: no team lets its members hurt each other until the next one says so. */
    public static void resetFriendlyFire() {
        for (int i = 0; i < FRIENDLY_FIRE.length(); i++) {
            FRIENDLY_FIRE.set(i, 0L);
        }
    }

    /** The table as it stands, a bit a team — what {@link TeamsNetwork} sends. */
    public static long[] friendlyFireWords() {
        long[] words = new long[FRIENDLY_FIRE.length()];
        for (int i = 0; i < words.length; i++) {
            words[i] = FRIENDLY_FIRE.get(i);
        }
        return words;
    }

    /** A client taking the table a server sent ({@link TeamsNetwork}). */
    static void applyFriendlyFire(long[] words) {
        for (int i = 0; i < FRIENDLY_FIRE.length(); i++) {
            FRIENDLY_FIRE.set(i, i < words.length ? words[i] : 0L);
        }
    }

    // ---- for graphs ----

    /**
     * {@code actor}'s team — Unreal's {@code GetGenericTeamId}: its AI controller's, or the one it was put on.
     *
     * @param actor whose; unwired, this script's own body
     * @return 0 to 254, or 255 for none
     */
    @ScriptCallable(pure = true, keywords = {"team", "side", "faction"})
    public static int getGenericTeamId(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        return teamOf(actor);
    }

    /**
     * <b>Puts {@code actor} on team {@code teamId}</b> — Unreal's {@code SetGenericTeamId}: on its AI controller when it
     * has one; any other entity — a vanilla mob it summoned, a player — keeps it on itself, through a save. 255 takes it
     * off teams.
     *
     * @param actor  whose; unwired, this script's own body
     * @param teamId 0 to 254, or 255 for none
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY, keywords = {"team", "side", "faction", "summon", "ally"})
    public static void setGenericTeamId(@ScriptPin(defaultToSelf = true) @Nullable Entity actor, int teamId) {
        if (actor == null) {
            return;
        }
        int team = Math.max(0, Math.min(TeamAgent.NO_TEAM, teamId));
        TeamAgent agent = agentOf(actor);
        if (agent != null) {
            agent.setGenericTeamId(team);
        } else if (team == TeamAgent.NO_TEAM) {
            actor.removeData(ESAttachments.TEAM);
        } else {
            actor.setData(ESAttachments.TEAM, team);
        }
    }

    /**
     * How {@code actor} takes {@code other} — Unreal's {@code GetTeamAttitudeTowards}: friendly, neutral or hostile.
     *
     * @param actor whose view; unwired, this script's own body
     * @param other of whom
     */
    @ScriptCallable(pure = true, keywords = {"team", "ally", "enemy", "friend", "hostile"})
    public static TeamAttitude getTeamAttitudeTowards(@ScriptPin(defaultToSelf = true) @Nullable Entity actor,
                                                      @Nullable Entity other) {
        return attitude(actor, other);
    }

    /**
     * <b>Whether {@code instigator} may hurt {@code damagedActor}</b> — Lyra's {@code CanCauseDamage}: yes unless our
     * teams make them friends ({@link #friendsByTeam}) and the instigator's team keeps friendly fire off. Every damage
     * arriving is asked this ({@code TeamDamageGate}); an attack's sweep leaves out who it may not hurt.
     *
     * @param instigator   who would be responsible; unwired, this script's own body
     * @param damagedActor who would be hurt — Lyra's Target
     */
    @ScriptCallable(pure = true, keywords = {"team", "friendly fire", "ally", "hurt"})
    public static boolean canCauseDamage(@ScriptPin(defaultToSelf = true) @Nullable Entity instigator,
                                         @Nullable Entity damagedActor) {
        return !friendsByTeam(instigator, damagedActor) || isFriendlyFire(teamOf(instigator));
    }

    /**
     * <b>Whether team {@code teamId}'s members may hurt each other</b> — a vanilla scoreboard team's friendly fire, which
     * Unreal and Lyra have no word for. Off for every team when the server starts. A single blow that is to hurt allies
     * says so itself instead (an attack's or a damage node's Hit Allies).
     *
     * @param teamId       0 to 254; none has no members to hurt each other
     * @param friendlyFire whether they may
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY, keywords = {"team", "friendly fire", "ally"})
    public static void setFriendlyFire(int teamId, boolean friendlyFire) {
        if (teamId < 0 || teamId >= TeamAgent.NO_TEAM) {
            return;
        }
        long bit = 1L << (teamId & 63);
        int word = teamId >>> 6;
        long was;
        long now;
        do {
            was = FRIENDLY_FIRE.get(word);
            now = friendlyFire ? was | bit : was & ~bit;
        } while (!FRIENDLY_FIRE.compareAndSet(word, was, now));
        if (now != was) {
            TeamsNetwork.tellEveryone();
        }
    }

    /**
     * Whether team {@code teamId}'s members may hurt each other — see {@link #setFriendlyFire}.
     *
     * @param teamId 0 to 254
     */
    @ScriptCallable(pure = true, keywords = {"team", "friendly fire", "ally"})
    public static boolean isFriendlyFire(int teamId) {
        return teamId >= 0 && teamId < TeamAgent.NO_TEAM
                && (FRIENDLY_FIRE.get(teamId >>> 6) & (1L << (teamId & 63))) != 0L;
    }
}
