package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiFunction;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Teams and how they take each other — Unreal's {@code FGenericTeamId} statics, with a team named by a gameplay tag
 * ({@code team.ares}) where Unreal's is a number (doc 52 §4.19.21): readable, picked from the declared tags, and added to
 * by another mod's own tag table.
 *
 * <p>How two teams take each other is, in order: what a graph or Java set while the server runs
 * ({@link #setTeamAttitude}); what the team settings tables say ({@link TeamSettings}, the {@code es_team_settings}
 * assets, read by {@link TeamSettingsTables}); and else Unreal's default — the same team friendly, two that differ
 * hostile. {@link TeamAgent#NO_TEAM} is not special to that: two bodies on no team are one team, as Unreal's two NoTeam
 * agents are. A solver set from Java replaces the whole answer, as Unreal's {@code SetAttitudeSolver} does.
 *
 * <p>Ours added (doc 50 §6.3, off unless the server says): where a side carries no team of its own, two bodies vanilla
 * calls allied — one scoreboard team, a pet and its owner — are friendly ({@code perception.vanillaAlliesAreFriendly}).
 *
 * <p>Any entity can be on a team (doc 52 §4.19.20). Unreal's team is its agent's: an AI controller, a pawn whose class
 * says so. A body here is answered for by the team agent in its trees (its {@code ai_controller}); an entity with none
 * — a vanilla mob somebody summoned, a player — is put on a team by {@link #setTeam}, which keeps it on the entity
 * itself ({@link ESAttachments#TEAM}). One team an entity, as Unreal's and a vanilla scoreboard's: a body that sides
 * with two teams is a team of its own, friendly to both in a table.
 *
 * <p>Who may hurt whom: Unreal's engine has no answer; Lyra's is {@code ULyraTeamSubsystem::CanCauseDamage}, asked by
 * its damage execution — different teams may, the same team may not. {@link #canCauseDamage} is that much of it
 * (Lyra's source is not here to check the rest against). Ours past it: a side on no team may hurt and be hurt by
 * anybody (an AI controller left on its default is on no team, and those could not otherwise hurt each other); and a
 * team whose members may hurt each other (a table's Friendly Fire, or {@link #setFriendlyFire}, as a vanilla scoreboard
 * team's). The graph functions here are ours too: Unreal's team calls are C++ only.
 */
@ScriptClass(category = "es_ai/es_team")
public final class Teams {

    /** The source Java declares into ({@link #register}) — listed in the editor as a read-only table. */
    public static final String JAVA = "java";
    /** What a table the editor writes is declared under until the next read of the library. */
    public static final String EDITOR = "editor";

    /** Two teams, one way round. */
    record Pair(GameplayTag from, GameplayTag towards) {}

    /** Friendly fire a team, and attitudes a pair — one layer: the tables, or what was set while running. */
    record Layer(Map<GameplayTag, Boolean> friendlyFire, Map<Pair, TeamAttitude> attitudes) {
        static final Layer EMPTY = new Layer(Map.of(), Map.of());
    }

    private static final BiFunction<GameplayTag, GameplayTag, TeamAttitude> DEFAULT_SOLVER = Teams::defaultAttitude;
    private static volatile BiFunction<GameplayTag, GameplayTag, TeamAttitude> solver = DEFAULT_SOLVER;

    /** Every table declared, by its source: a path under the library, {@link #EDITOR}, {@link #JAVA}. */
    private static final Map<String, TeamSettings> SOURCES = new TreeMap<>();
    /** The tables, folded: files in path order, then the editor's, then Java's — the later word wins. */
    private static volatile Layer declared = Layer.EMPTY;
    /**
     * What was set while the server runs — not saved: what is to hold from the start is a table's. Forgotten when the
     * server stops ({@link #resetOverrides}); sent to every client as it changes ({@link TeamsNetwork}).
     */
    private static volatile Layer overrides = Layer.EMPTY;

    private Teams() {}

    // ---- teams and how they take each other ----

    /** How team {@code a} takes team {@code b} — Unreal's {@code FGenericTeamId::GetAttitude(TeamA, TeamB)}. */
    public static TeamAttitude solve(GameplayTag a, GameplayTag b) {
        TeamAttitude attitude = solver.apply(a == null ? GameplayTag.NONE : a, b == null ? GameplayTag.NONE : b);
        return attitude == null ? TeamAttitude.NEUTRAL : attitude;
    }

    /** Puts a solver of the game's own in place — Unreal's {@code SetAttitudeSolver}: the whole answer, tables and all. */
    public static void setAttitudeSolver(BiFunction<GameplayTag, GameplayTag, TeamAttitude> solver) {
        Teams.solver = solver == null ? DEFAULT_SOLVER : solver;
    }

    /** Unreal's {@code ResetAttitudeSolver}: back to what was set, the tables, and the same team friendly. */
    public static void resetAttitudeSolver() {
        solver = DEFAULT_SOLVER;
    }

    /** What was set while running, else the tables, else the same team friendly and another hostile. */
    private static TeamAttitude defaultAttitude(GameplayTag a, GameplayTag b) {
        Pair pair = new Pair(a, b);
        TeamAttitude set = overrides.attitudes().get(pair);
        if (set != null) {
            return set;
        }
        TeamAttitude table = declared.attitudes().get(pair);
        if (table != null) {
            return table;
        }
        return a.equals(b) ? TeamAttitude.FRIENDLY : TeamAttitude.HOSTILE;
    }

    /** Whether {@code team}'s members may hurt each other: what was set while running, else its table's word, else not. */
    public static boolean friendlyFire(@Nullable GameplayTag team) {
        if (team == null || !team.isValid()) {
            return false;
        }
        Boolean set = overrides.friendlyFire().get(team);
        if (set != null) {
            return set;
        }
        return Boolean.TRUE.equals(declared.friendlyFire().get(team));
    }

    // ---- the tables ----

    /**
     * Declares the table read from {@code source}, replacing what that source declared before — what
     * {@link TeamSettingsTables} does with every file, and the editor with a table it writes.
     */
    public static synchronized void declare(String source, TeamSettings settings) {
        SOURCES.put(source, settings == null ? TeamSettings.EMPTY : settings);
        fold();
    }

    /** Takes back everything {@code source} declared. */
    public static synchronized void removeSource(String source) {
        if (SOURCES.remove(source) != null) {
            fold();
        }
    }

    /**
     * Java's word — teams and attitudes a mod declares from code, beside the tables authors write, and over them
     * where the two disagree: "Java is the first channel". Added to what Java declared before.
     */
    public static void register(TeamSettings more) {
        add(JAVA, more);
    }

    /**
     * Adds to what {@code source} declared rather than replacing it — Java's ({@link #register}), and the editor's, which
     * is handed one table at a time with no path and must not take one table's rows away by declaring another; the read
     * of the whole library a save ends with takes it back ({@code TeamSettingsTables.reload}).
     */
    public static synchronized void add(String source, TeamSettings more) {
        TeamSettings now = SOURCES.getOrDefault(source, TeamSettings.EMPTY);
        List<TeamSettings.TeamDef> teams = new ArrayList<>(now.teams());
        teams.addAll(more.teams());
        List<TeamSettings.AttitudeDef> attitudes = new ArrayList<>(now.attitudes());
        attitudes.addAll(more.attitudes());
        SOURCES.put(source, new TeamSettings(teams, attitudes));
        fold();
    }

    /**
     * The three standard sides (es-builtin-res sheet) — {@code team.friendly}, {@code team.monsters},
     * {@code team.neutral} — into Java's
     * table: the neutral side neutral to the other two, both ways; friendly and the monsters hostile as two teams are
     * by default. Nobody is put on any of them: a developer does that where they want it.
     */
    public static void registerStandard() {
        register(new TeamSettings(
                List.of(
                        new TeamSettings.TeamDef(
                                EsGameplayTags.TEAM_FRIENDLY, false, "The players' side and its allies"),
                        new TeamSettings.TeamDef(EsGameplayTags.TEAM_MONSTERS, false, "The monsters' side"),
                        new TeamSettings.TeamDef(EsGameplayTags.TEAM_NEUTRAL, false, "Neutral to both other sides")),
                List.of(
                        new TeamSettings.AttitudeDef(
                                EsGameplayTags.TEAM_NEUTRAL, EsGameplayTags.TEAM_FRIENDLY, TeamAttitude.NEUTRAL, true),
                        new TeamSettings.AttitudeDef(
                                EsGameplayTags.TEAM_NEUTRAL,
                                EsGameplayTags.TEAM_MONSTERS,
                                TeamAttitude.NEUTRAL,
                                true))));
    }

    /** What Java declared, as a table — the editor's read-only {@code java} table. */
    public static synchronized TeamSettings javaDefined() {
        return SOURCES.getOrDefault(JAVA, TeamSettings.EMPTY);
    }

    private static void fold() {
        List<TeamSettings> order = new ArrayList<>();
        SOURCES.forEach((source, settings) -> {
            if (!EDITOR.equals(source) && !JAVA.equals(source)) {
                order.add(settings);
            }
        });
        if (SOURCES.containsKey(EDITOR)) {
            order.add(SOURCES.get(EDITOR));
        }
        if (SOURCES.containsKey(JAVA)) {
            order.add(SOURCES.get(JAVA));
        }
        Map<GameplayTag, Boolean> friendlyFire = new HashMap<>();
        Map<Pair, TeamAttitude> attitudes = new HashMap<>();
        for (TeamSettings settings : order) {
            for (TeamSettings.TeamDef team : settings.teams()) {
                if (team.team().isValid()) {
                    friendlyFire.put(team.team(), team.friendlyFire());
                }
            }
            for (TeamSettings.AttitudeDef row : settings.attitudes()) {
                attitudes.put(new Pair(row.from(), row.towards()), row.attitude());
                if (row.bothWays()) {
                    attitudes.put(new Pair(row.towards(), row.from()), row.attitude());
                }
            }
        }
        declared = new Layer(Map.copyOf(friendlyFire), Map.copyOf(attitudes));
    }

    // ---- what was set while running ----

    /** The server stopped: what was set while it ran is forgotten. */
    public static void resetOverrides() {
        overrides = Layer.EMPTY;
    }

    /** What was set while running, as {@link TeamsNetwork} sends it. */
    static Layer overrides() {
        return overrides;
    }

    /** A client taking what the server set ({@link TeamsNetwork}). */
    static void applyOverrides(Layer layer) {
        overrides = layer == null ? Layer.EMPTY : layer;
    }

    private static void changeOverrides(Map<GameplayTag, Boolean> friendlyFire, Map<Pair, TeamAttitude> attitudes) {
        Layer now = new Layer(Map.copyOf(friendlyFire), Map.copyOf(attitudes));
        if (now.equals(overrides)) {
            return;
        }
        overrides = now;
        TeamsNetwork.tellEveryone();
    }

    // ---- an entity's team ----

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
    public static GameplayTag teamOf(@Nullable Entity entity) {
        return entity == null ? TeamAgent.NO_TEAM : teamOf(entity, agentOf(entity));
    }

    private static GameplayTag teamOf(Entity entity, @Nullable TeamAgent agent) {
        if (agent != null) {
            return agent.team();
        }
        // asked before read: getData puts the default on an entity that had none
        return entity.hasData(ESAttachments.TEAM) ? entity.getData(ESAttachments.TEAM) : TeamAgent.NO_TEAM;
    }

    /**
     * How {@code from} takes {@code towards} — Unreal's {@code FGenericTeamId::GetAttitude(ActorA, ActorB)}: by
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
            attitude = solve(teamOf(from, null), teamOf(towards));
        } else {
            attitude = TeamAttitude.NEUTRAL;
        }
        if (attitude == TeamAttitude.NEUTRAL
                && (!hasTeam(from) || !hasTeam(towards))
                && ESServerConfig.perceptionVanillaAlliesAreFriendly()
                && (from.isAlliedTo(towards) || towards.isAlliedTo(from))) {
            return TeamAttitude.FRIENDLY;
        }
        return attitude;
    }

    /**
     * Whether our teams make {@code towards} a friend of {@code from}: both on a team, neither on
     * {@link TeamAgent#NO_TEAM}, and {@code from} takes it as friendly. What vanilla's own allies question answers yes to
     * as well ({@code EntityMixin}), so a vanilla mob neither picks a teammate as its target nor turns on one that hurt it.
     *
     * <p>No team is nobody's side here, where Unreal's attitude has two of it friendly: an AI controller left on its
     * default would otherwise be every other default one's ally, and none of them could hurt another.
     */
    public static boolean friendsByTeam(@Nullable Entity from, @Nullable Entity towards) {
        if (from == null || towards == null || from == towards) {
            return false;
        }
        TeamAgent agent = agentOf(from);
        GameplayTag mine = teamOf(from, agent);
        if (!mine.isValid()) {
            return false;
        }
        GameplayTag theirs = teamOf(towards);
        if (!theirs.isValid()) {
            return false;
        }
        return (agent != null ? agent.attitudeTowards(towards) : solve(mine, theirs)) == TeamAttitude.FRIENDLY;
    }

    /**
     * What our teams say about vanilla's allies question, where they have a say: {@link #friendsByTeam} when both
     * are on a team, null when either is not — and then vanilla answers as it always did (a scoreboard team, a pet's
     * owner). Where both are, ours is the whole answer: two teams of ours that are not friends are not allied, a scoreboard
     * team or two illagers notwithstanding.
     */
    @Nullable
    public static Boolean alliedByTeams(@Nullable Entity one, @Nullable Entity other) {
        if (one == null || other == null || one == other) {
            return null;
        }
        if (!teamOf(one).isValid() || !teamOf(other).isValid()) {
            return null;
        }
        return friendsByTeam(one, other);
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

    // ---- for graphs ----

    /**
     * {@code actor}'s team: its AI controller's, or the one it was put on.
     *
     * @param actor whose; unwired, this script's own body
     * @return its team's tag; none when it is on no team
     * @implNote Unreal's {@code GetGenericTeamId}.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"team", "side", "faction", "generic team id"})
    public static GameplayTag getTeam(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        return teamOf(actor);
    }

    /**
     * Puts {@code actor} on {@code team}: on its AI controller when it has one; any other entity — a vanilla mob it
     * summoned, a player — keeps it on itself, through a save. None takes it off teams.
     *
     * @param actor whose; unwired, this script's own body
     * @param team  the team's tag; none for no team
     * @implNote Unreal's {@code SetGenericTeamId}.
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"team", "side", "faction", "summon", "ally", "generic team id"})
    public static void setTeam(@ScriptPin(defaultToSelf = true) @Nullable Entity actor, @Nullable GameplayTag team) {
        if (actor == null) {
            return;
        }
        GameplayTag to = team == null ? TeamAgent.NO_TEAM : team;
        TeamAgent agent = agentOf(actor);
        if (agent != null) {
            agent.setTeam(to);
            // the agent answers now: a team kept on the entity from before would only be a second, stale word
            actor.removeData(ESAttachments.TEAM);
        } else if (!to.isValid()) {
            actor.removeData(ESAttachments.TEAM);
        } else {
            actor.setData(ESAttachments.TEAM, to);
        }
    }

    /**
     * How {@code actor} takes {@code other}: friendly, neutral or hostile.
     *
     * @param actor whose view; unwired, this script's own body
     * @param other of whom
     * @implNote Unreal's {@code GetTeamAttitudeTowards}.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"team", "ally", "enemy", "friend", "hostile"})
    public static TeamAttitude getTeamAttitudeTowards(
            @ScriptPin(defaultToSelf = true) @Nullable Entity actor, @Nullable Entity other) {
        return attitude(actor, other);
    }

    /**
     * How team {@code teamA} takes team {@code teamB}: what was set while running, the tables, or the same team friendly
     * and another hostile.
     *
     * @param teamA whose view
     * @param teamB of which team
     * @implNote Unreal's {@code FGenericTeamId::GetAttitude(TeamA, TeamB)}.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"team", "ally", "enemy", "friend", "hostile", "relation"})
    public static TeamAttitude getAttitude(@Nullable GameplayTag teamA, @Nullable GameplayTag teamB) {
        return solve(teamA, teamB);
    }

    /**
     * Whether {@code instigator} may hurt {@code damagedActor}: yes, unless both are on a team, the instigator takes the
     * other as friendly, and the instigator's team keeps friendly fire off. Damage reaching a living body is checked this
     * way, unless the blow says Hit Allies; an attack's sweep leaves out who it may not hurt.
     *
     * @param instigator   who would be responsible; unwired, this script's own body
     * @param damagedActor who would be hurt
     * @implNote Lyra's {@code CanCauseDamage}, whose {@code damagedActor} is its Target. The check on arriving damage is
     *           {@code TeamDamageGate}; the friendship test is {@link #friendsByTeam}.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"team", "friendly fire", "ally", "hurt"})
    public static boolean canCauseDamage(
            @ScriptPin(defaultToSelf = true) @Nullable Entity instigator, @Nullable Entity damagedActor) {
        return !friendsByTeam(instigator, damagedActor) || friendlyFire(teamOf(instigator));
    }

    /**
     * Sets how {@code from} takes {@code towards} while the server runs — over the tables, until the server stops or
     * {@link #clearTeamOverrides}. What is to hold from the start belongs in a team settings table.
     *
     * @param from     whose view
     * @param towards  of which team
     * @param attitude friendly, neutral or hostile
     * @param bothWays {@code towards} takes {@code from} the same way
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"team", "ally", "enemy", "relation", "attitude"})
    public static void setTeamAttitude(
            @Nullable GameplayTag from,
            @Nullable GameplayTag towards,
            @Nullable TeamAttitude attitude,
            boolean bothWays) {
        if (from == null || towards == null || attitude == null) {
            return;
        }
        Map<Pair, TeamAttitude> attitudes = new LinkedHashMap<>(overrides.attitudes());
        attitudes.put(new Pair(from, towards), attitude);
        if (bothWays) {
            attitudes.put(new Pair(towards, from), attitude);
        }
        changeOverrides(overrides.friendlyFire(), attitudes);
    }

    /**
     * Whether {@code team}'s members may hurt each other, while the server runs — over its table's Friendly Fire, until
     * the server stops or {@link #clearTeamOverrides}. A single blow that is to hurt allies says so itself
     * instead (an attack's or a damage node's Hit Allies).
     *
     * @param team         the team; none has no members to hurt each other
     * @param friendlyFire whether they may
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"team", "friendly fire", "ally"})
    public static void setFriendlyFire(@Nullable GameplayTag team, boolean friendlyFire) {
        if (team == null || !team.isValid()) {
            return;
        }
        Map<GameplayTag, Boolean> friendly = new LinkedHashMap<>(overrides.friendlyFire());
        friendly.put(team, friendlyFire);
        changeOverrides(friendly, overrides.attitudes());
    }

    /**
     * Whether {@code team}'s members may hurt each other — what was set while running, else its table's Friendly Fire.
     *
     * @param team the team
     */
    @ScriptCallable(
            pure = true,
            keywords = {"team", "friendly fire", "ally"})
    public static boolean isFriendlyFire(@Nullable GameplayTag team) {
        return friendlyFire(team);
    }

    /** Forgets everything set while running — back to what the team settings tables say. */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"team", "reset", "friendly fire", "attitude"})
    public static void clearTeamOverrides() {
        changeOverrides(Map.of(), Map.of());
    }
}
