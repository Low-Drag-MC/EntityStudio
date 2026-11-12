package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.withPlayerHealth;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamAgent;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamAttitude;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamSettings;
import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import com.lowdragmc.entitystudio.runtime.asset.TeamSettingsCodec;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.combat.AttackActions;
import com.lowdragmc.entitystudio.runtime.combat.AttackExclusion;
import com.lowdragmc.entitystudio.runtime.combat.AttackInfo;
import com.lowdragmc.entitystudio.runtime.combat.EsDamage;
import com.lowdragmc.entitystudio.runtime.combat.EsDamageSource;
import com.lowdragmc.entitystudio.runtime.combat.TeamDamageGate;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.sensing.Sensor;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.monster.Vindicator;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>Teams on any entity, who may hurt whom, and vanilla's targeting hearing it</b> (doc 52 §4.19.20–§4.19.21):
 * Unreal's {@code SetGenericTeamId} / {@code GetTeamAttitudeTowards} with a team named by a tag ({@link Teams}), the team
 * settings tables, Lyra's {@code CanCauseDamage} at every damage's door ({@link TeamDamageGate}), and vanilla's allies and
 * can-attack questions answering for teammates ({@code EntityMixin}, {@code LivingEntityMixin}, {@code TamableAnimalMixin},
 * {@code AbstractIllagerMixin}).
 *
 * <p>⚠️ Each test its own teams: what is set while running is one table for the server, and a batch runs side by side.
 * Everything here happens in the tick it is spawned in: a body standing outside the small template is in a neighbouring
 * test's ground, which takes its entities away as it finishes.
 */
@GameTestHolder(EntityStudio.MODID)
public final class TeamGameTest {

    private static final float EPS = 1e-3f;

    private TeamGameTest() {}

    private static GameplayTag team(String name) {
        return GameplayTag.of("team.test." + name);
    }

    /**
     * ⭐ A vanilla mob put on a team is on it — by its team, its attitude to others, through a save — and put on none is on
     * none again, nothing left on it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aVanillaMobPutOnATeamKeepsItThroughASave(GameTestHelper helper) {
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        Pig mate = pig(helper, new BlockPos(3, 2, 1));
        Pig other = pig(helper, new BlockPos(5, 2, 1));
        Pig nobody = pig(helper, new BlockPos(1, 2, 3));
        assertTrue(helper, "on no team to begin with", !Teams.hasTeam(pig) && Teams.teamOf(pig) == TeamAgent.NO_TEAM);

        Teams.setTeam(pig, team("save"));
        Teams.setTeam(mate, team("save"));
        Teams.setTeam(other, team("save_other"));
        assertEq(helper, "⭐ put on its team", team("save"), Teams.getTeam(pig));
        assertEq(helper, "a teammate is a friend", TeamAttitude.FRIENDLY, Teams.getTeamAttitudeTowards(pig, mate));
        assertEq(helper, "another team, hostile", TeamAttitude.HOSTILE, Teams.getTeamAttitudeTowards(pig, other));
        assertEq(helper, "nobody's, neutral", TeamAttitude.NEUTRAL, Teams.getTeamAttitudeTowards(pig, nobody));

        CompoundTag saved = pig.saveWithoutId(new CompoundTag());
        Pig loaded = EntityType.PIG.create(helper.getLevel());
        if (loaded == null) {
            helper.fail("no pig");
            return;
        }
        loaded.load(saved);
        assertEq(helper, "⭐ and still on it, saved and loaded", team("save"), Teams.teamOf(loaded));

        Teams.setTeam(pig, GameplayTag.NONE);
        assertTrue(
                helper,
                "⭐ put on none: on none, nothing kept",
                !Teams.hasTeam(pig) && !pig.hasData(ESAttachments.TEAM));
        assertEq(
                helper,
                "and neutral to its old teammate",
                TeamAttitude.NEUTRAL,
                Teams.getTeamAttitudeTowards(pig, mate));
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A team settings table says how teams take each other</b>: a pair's row, one way or both; a team's friendly
     * fire; what is set while running over the table, until cleared; the table taken back, the default again. And the
     * table survives its codec.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTeamSettingsTableSaysHowTeamsTakeEachOther(GameTestHelper helper) {
        GameplayTag ares = team("table_ares");
        GameplayTag mercenary = team("table_mercenary");
        GameplayTag villager = team("table_villager");
        TeamSettings table = new TeamSettings(
                List.of(new TeamSettings.TeamDef(mercenary, true, "Mercenaries")),
                List.of(
                        new TeamSettings.AttitudeDef(mercenary, ares, TeamAttitude.FRIENDLY, true),
                        new TeamSettings.AttitudeDef(villager, ares, TeamAttitude.NEUTRAL, false)));
        assertEq(
                helper,
                "⭐ the table survives its codec",
                table,
                TeamSettingsCodec.read(TeamSettingsCodec.write(table)));
        assertEq(
                helper,
                "before the table: another team is hostile",
                TeamAttitude.HOSTILE,
                Teams.getAttitude(mercenary, ares));
        Teams.declare("test:teams", table);
        try {
            assertEq(helper, "⭐ a row both ways: friendly", TeamAttitude.FRIENDLY, Teams.getAttitude(mercenary, ares));
            assertEq(helper, "and the other way round", TeamAttitude.FRIENDLY, Teams.getAttitude(ares, mercenary));
            assertEq(
                    helper,
                    "⭐ a row one way: neutral that way",
                    TeamAttitude.NEUTRAL,
                    Teams.getAttitude(villager, ares));
            assertEq(helper, "and the default the other", TeamAttitude.HOSTILE, Teams.getAttitude(ares, villager));
            assertTrue(helper, "⭐ the table's friendly fire", Teams.isFriendlyFire(mercenary));
            assertTrue(helper, "a team with no row keeps it off", !Teams.isFriendlyFire(ares));

            Pig hired = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
            Pig queen = withPlayerHealth(pig(helper, new BlockPos(3, 2, 1)));
            Pig hiredToo = withPlayerHealth(pig(helper, new BlockPos(5, 2, 1)));
            Teams.setTeam(hired, mercenary);
            Teams.setTeam(queen, ares);
            Teams.setTeam(hiredToo, mercenary);
            assertTrue(helper, "⭐ friends across the two teams: allies to vanilla", hired.isAlliedTo(queen));
            assertTrue(helper, "and her blow on him refused", !Teams.canCauseDamage(queen, hired));
            assertTrue(
                    helper,
                    "⭐ two mercenaries may hurt each other (their friendly fire)",
                    Teams.canCauseDamage(hired, hiredToo));

            Teams.setTeamAttitude(mercenary, ares, TeamAttitude.HOSTILE, true);
            Teams.setFriendlyFire(mercenary, false);
            assertEq(
                    helper,
                    "⭐ set while running: over the table",
                    TeamAttitude.HOSTILE,
                    Teams.getAttitude(ares, mercenary));
            assertTrue(helper, "friendly fire too", !Teams.isFriendlyFire(mercenary));
            assertTrue(helper, "and vanilla hears it", !hired.isAlliedTo(queen));
            Teams.clearTeamOverrides();
            assertEq(helper, "⭐ cleared: the table again", TeamAttitude.FRIENDLY, Teams.getAttitude(ares, mercenary));
            assertTrue(helper, "its friendly fire again", Teams.isFriendlyFire(mercenary));
        } finally {
            Teams.clearTeamOverrides();
            Teams.removeSource("test:teams");
        }
        assertEq(
                helper,
                "⭐ the table taken back: the default",
                TeamAttitude.HOSTILE,
                Teams.getAttitude(mercenary, ares));
        assertTrue(helper, "and no friendly fire", !Teams.isFriendlyFire(mercenary));
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Vanilla's targeting leaves a teammate alone</b>, every way: a goal's choice ({@code TargetingConditions}),
     * a brain's ({@code Sensor.isEntityAttackable}), Hurt By Target — which turns on whoever hurt it — and a target it
     * already had, dropped when that body joins its side ({@code TargetGoal.canContinueToUse}, which asks
     * {@code canAttack}). Each against a body of another team beside it, which it does take.
     *
     * <p>⚠️ Their clocks put on: Hurt By Target goes by when the last blow came, and a body spawned this tick is at tick 0
     * — the time it starts from, so a blow then is no news to it, from anybody.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void vanillaTargetingLeavesATeammateAlone(GameTestHelper helper) {
        IronGolem golem = helper.spawnWithNoFreeWill(EntityType.IRON_GOLEM, new BlockPos(1, 2, 1));
        IronGolem mate = helper.spawnWithNoFreeWill(EntityType.IRON_GOLEM, new BlockPos(3, 2, 1));
        IronGolem other = helper.spawnWithNoFreeWill(EntityType.IRON_GOLEM, new BlockPos(5, 2, 1));
        Piglin piglin = helper.spawnWithNoFreeWill(EntityType.PIGLIN, new BlockPos(3, 2, 3));
        GameplayTag side = team("target");
        Teams.setTeam(golem, side);
        Teams.setTeam(mate, side);
        Teams.setTeam(piglin, side);
        Teams.setTeam(other, team("target_other"));
        mate.tickCount = 20;
        other.tickCount = 20;
        try {
            assertTrue(helper, "⭐ allies to vanilla, both ways", golem.isAlliedTo(mate) && mate.isAlliedTo(golem));
            assertTrue(helper, "another team is not", !golem.isAlliedTo(other));
            TargetingConditions combat = TargetingConditions.forCombat().ignoreLineOfSight();
            assertTrue(helper, "⭐ a goal does not take a teammate as a target", !combat.test(golem, mate));
            assertTrue(helper, "and does take the other team's", combat.test(golem, other));
            assertTrue(helper, "⭐ nor does a brain", !Sensor.isEntityAttackable(piglin, mate));
            assertTrue(helper, "which does take the other team's", Sensor.isEntityAttackable(piglin, other));

            Teams.setFriendlyFire(side, true);
            float before = mate.getHealth();
            mate.hurt(helper.getLevel().damageSources().mobAttack(golem), 2f);
            other.hurt(helper.getLevel().damageSources().mobAttack(golem), 2f);
            assertTrue(
                    helper,
                    "the teammate's blow landed (friendly fire on): " + mate.getHealth(),
                    mate.getHealth() < before && mate.getLastHurtByMob() == golem);
            assertTrue(helper, "⭐ and it does not turn on its teammate", !new HurtByTargetGoal(mate).canUse());
            assertTrue(helper, "where one of another team does", new HurtByTargetGoal(other).canUse());

            golem.setTarget(other);
            HurtByTargetGoal chasing = new HurtByTargetGoal(golem);
            assertTrue(helper, "after the other team's body: it goes on", chasing.canContinueToUse());
            Teams.setTeam(other, side);
            assertTrue(helper, "⭐ that body joins its side: it lets it be", !chasing.canContinueToUse());
        } finally {
            Teams.setFriendlyFire(side, false);
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>A tamed animal and an illager on teams of ours answer by them</b>: vanilla answers a tamed wolf's allies
     * question by its owner, and makes every two illagers allies — a wolf on a team, its owner on none, took its own
     * teammates for strangers, and two illagers on enemy teams of ours were allies. Where either is on no team of ours,
     * vanilla's word stands.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void tamedAnimalsAndIllagersAnswerByOurTeams(GameTestHelper helper) {
        var owner = helper.makeMockServerPlayerInLevel();
        Wolf wolf = helper.spawnWithNoFreeWill(EntityType.WOLF, new BlockPos(1, 2, 1));
        wolf.tame(owner);
        Pig mate = pig(helper, new BlockPos(3, 2, 1));
        Pig stranger = pig(helper, new BlockPos(5, 2, 1));
        Teams.setTeam(wolf, team("pack"));
        Teams.setTeam(mate, team("pack"));
        Teams.setTeam(stranger, team("pack_other"));
        assertTrue(helper, "still its owner's, who is on no team", wolf.isAlliedTo(owner));
        assertTrue(helper, "⭐ a teammate of its own is an ally", wolf.isAlliedTo(mate));
        assertTrue(helper, "another team's is not", !wolf.isAlliedTo(stranger));

        Vindicator one = helper.spawnWithNoFreeWill(EntityType.VINDICATOR, new BlockPos(1, 2, 3));
        Vindicator two = helper.spawnWithNoFreeWill(EntityType.VINDICATOR, new BlockPos(3, 2, 3));
        assertTrue(helper, "two illagers on no team: allies, as vanilla has it", one.isAlliedTo(two));
        Teams.setTeam(one, team("raid_a"));
        Teams.setTeam(two, team("raid_b"));
        assertTrue(helper, "⭐ on enemy teams of ours: not allies", !one.isAlliedTo(two));
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A teammate takes nothing</b> — from our damage or vanilla's — unless the blow says it hurts allies or the team
     * lets its members hurt each other; another team, and a body on none, are hurt as ever, and hurt back. An attack's
     * hit gets through when the attack strikes allies; vanilla's aiming does not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void damageBetweenTeammatesIsRefusedUnlessSaidOtherwise(GameTestHelper helper) {
        Pig pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        Pig mate = withPlayerHealth(pig(helper, new BlockPos(3, 2, 1)));
        Pig other = withPlayerHealth(pig(helper, new BlockPos(5, 2, 1)));
        Pig nobody = withPlayerHealth(pig(helper, new BlockPos(1, 2, 3)));
        GameplayTag side = team("damage");
        Teams.setTeam(pig, side);
        Teams.setTeam(mate, side);
        Teams.setTeam(other, team("damage_other"));
        try {
            assertEq(helper, "⭐ ours on a teammate: nothing", 0f, EsDamage.apply(mate, 4f, pig, null, ""), EPS);
            assertEq(helper, "its health as it was", 20f, mate.getHealth(), EPS);
            assertTrue(
                    helper,
                    "⭐ vanilla's on a teammate: refused",
                    !mate.hurt(helper.getLevel().damageSources().mobAttack(pig), 4f));
            assertEq(helper, "its health as it was", 20f, mate.getHealth(), EPS);
            assertTrue(helper, "Can Cause Damage says so", !Teams.canCauseDamage(pig, mate));

            EsDamage.apply(other, 4f, pig, null, "");
            assertEq(helper, "another team's is hurt", 16f, other.getHealth(), EPS);
            EsDamage.apply(nobody, 4f, pig, null, "");
            assertEq(helper, "a body on no team is hurt", 16f, nobody.getHealth(), EPS);
            EsDamage.apply(pig, 4f, nobody, null, "");
            assertEq(helper, "and hurts back", 16f, pig.getHealth(), EPS);

            EsDamage.apply(mate, 4f, pig, null, "", true);
            assertEq(helper, "⭐ a blow that hurts allies gets through", 16f, mate.getHealth(), EPS);

            mate.invulnerableTime = 0;
            Teams.setFriendlyFire(side, true);
            EsDamage.apply(mate, 4f, pig, null, "");
            assertEq(helper, "⭐ friendly fire on: through", 12f, mate.getHealth(), EPS);
            Teams.setFriendlyFire(side, false);
            mate.invulnerableTime = 0;
            assertEq(helper, "and off again: nothing", 0f, EsDamage.apply(mate, 4f, pig, null, ""), EPS);

            var type = EsDamage.type(helper.getLevel(), pig, "");
            EsDamageSource striking = EsDamageSource.builder(type)
                    .instigator(pig)
                    .attack(new AttackInfo(pig, null, "Slash", 1, 0, new AttackActions(), true, true))
                    .build();
            assertTrue(
                    helper,
                    "⭐ the hit of an attack that strikes allies gets through",
                    !TeamDamageGate.refuses(striking, mate));
            EsDamageSource struck = EsDamageSource.builder(type)
                    .instigator(pig)
                    .attack(new AttackInfo(pig, null, "Slash", 1, 0, new AttackActions(), true))
                    .build();
            assertTrue(helper, "one that does not is refused", TeamDamageGate.refuses(struck, mate));
            EsDamageSource aimed = EsDamageSource.builder(type)
                    .instigator(pig)
                    .attack(AttackInfo.vanilla(pig, pig))
                    .build();
            assertTrue(helper, "and vanilla's aiming", TeamDamageGate.refuses(aimed, mate));

            mate.invulnerableTime = 0;
            assertEq(
                    helper,
                    "⭐ an effect's damage from a teammate: nothing",
                    0f,
                    EsDamage.deal(mate, 4f, EsDamage.effectSource(mate, null, pig)),
                    EPS);
        } finally {
            Teams.setFriendlyFire(side, false);
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>A refused blow is heard by nobody</b>: the gate is first, so a body's own On Damage Incoming — any incoming
     * listener after it — never hears a blow its side refused, as Unreal's {@code ShouldTakeDamage} turns one away before
     * anything reacts. One that lands is heard.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRefusedBlowIsHeardByNobody(GameTestHelper helper) {
        Pig pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        Pig mate = withPlayerHealth(pig(helper, new BlockPos(3, 2, 1)));
        Teams.setTeam(pig, team("heard"));
        Teams.setTeam(mate, team("heard"));
        int[] heard = {0};
        java.util.function.Consumer<net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent> ear =
                event -> {
                    if (event.getEntity() == mate) {
                        heard[0]++;
                    }
                };
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                net.neoforged.bus.api.EventPriority.HIGH,
                false,
                net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent.class,
                ear);
        try {
            EsDamage.apply(mate, 4f, pig, null, "");
            assertEq(helper, "⭐ the teammate's blow: not heard", 0, heard[0]);
            EsDamage.apply(mate, 4f, pig, null, "", true);
            assertEq(helper, "one that hurts allies: heard", 1, heard[0]);
        } finally {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(ear);
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>Two AI controllers on their default team</b> — none — are friends to perception, as Unreal's two NoTeam agents
     * are; but not allies to vanilla and free to hurt each other, as two bodies on no team are. Put on one team by Set
     * Team (their controllers'), they are allies and their blows refused — and the change is marked to go to their
     * clients.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void twoAgentsOnNoTeamStillHurtEachOther(GameTestHelper helper) {
        Pig pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        Pig mate = withPlayerHealth(pig(helper, new BlockPos(3, 2, 1)));
        for (Pig body : List.of(pig, mate)) {
            MoverPrefabs.giveBody(body, () -> {
                com.lowdragmc.entitystudio.runtime.prefab.ESObject root =
                        new com.lowdragmc.entitystudio.runtime.prefab.ESObject("Agent");
                root.addComponent(new com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent());
                return root;
            });
        }
        TeamAgent agent = Teams.agentOf(mate);
        if (agent == null) {
            helper.fail("no AI controller on the body");
            return;
        }
        assertEq(helper, "on no team", TeamAgent.NO_TEAM, Teams.teamOf(pig));
        assertEq(
                helper,
                "⭐ friends to perception, as Unreal's two NoTeam agents",
                TeamAttitude.FRIENDLY,
                Teams.attitude(pig, mate));
        assertTrue(helper, "⭐ not allies to vanilla", !pig.isAlliedTo(mate));
        EsDamage.apply(mate, 4f, pig, null, "");
        assertEq(helper, "⭐ and they hurt each other", 16f, mate.getHealth(), EPS);

        Teams.setTeam(pig, team("agents"));
        Teams.setTeam(mate, team("agents"));
        assertEq(helper, "put on a team: their controllers'", team("agents"), agent.team());
        assertTrue(
                helper,
                "and marked to go to its clients",
                agent instanceof com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent controller
                        && controller.isStateDirty());
        assertTrue(helper, "⭐ allies now", pig.isAlliedTo(mate));
        mate.invulnerableTime = 0;
        EsDamage.apply(mate, 4f, pig, null, "");
        assertEq(helper, "⭐ and the blow refused", 16f, mate.getHealth(), EPS);
        helper.succeed();
    }

    /**
     * ⭐ <b>A sweep leaves a teammate out</b> ({@link AttackExclusion}) — unless the attack hits allies, or the team lets
     * its members hurt each other; another team's is struck.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAttackLeavesTeammatesOutUnlessToldNot(GameTestHelper helper) {
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        Pig mate = pig(helper, new BlockPos(3, 2, 1));
        Pig other = pig(helper, new BlockPos(5, 2, 1));
        GameplayTag side = team("sweep");
        Teams.setTeam(pig, side);
        Teams.setTeam(mate, side);
        Teams.setTeam(other, team("sweep_other"));
        AttackExclusion sweep = new AttackExclusion(pig, false, false, false);
        try {
            assertTrue(helper, "⭐ a teammate left out", sweep.excludes(mate));
            assertTrue(helper, "another team's struck", !sweep.excludes(other));
            assertTrue(
                    helper,
                    "an attack that hits allies strikes it",
                    !new AttackExclusion(pig, false, false, true).excludes(mate));
            Teams.setFriendlyFire(side, true);
            assertTrue(helper, "⭐ friendly fire on: struck", !sweep.excludes(mate));
        } finally {
            Teams.setFriendlyFire(side, false);
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>A blast leaves a teammate out</b> as a body that cannot be damaged — not among those it reached, unhurt —
     * and another team's in it is hurt; with Hit Allies the teammate is hurt too.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlastLeavesTeammatesOutUnlessToldNot(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Vec3 origin = helper.absoluteVec(new Vec3(3.5, 2.45, 3.5));
        Pig causer = withPlayerHealth(pig(helper, new BlockPos(3, 2, 1)));
        Pig mate = withPlayerHealth(pig(helper, new BlockPos(2, 2, 3)));
        Pig other = withPlayerHealth(pig(helper, new BlockPos(4, 2, 3)));
        Teams.setTeam(causer, team("blast"));
        Teams.setTeam(mate, team("blast"));
        Teams.setTeam(other, team("blast_other"));

        List<Entity> reached =
                EsDamage.applyRadial(helper.getLevel(), 4f, origin, 3f, "", List.of(), causer, causer, true, "");
        assertTrue(
                helper,
                "⭐ the teammate is not among those it reached: " + reached,
                !reached.contains(mate) && reached.contains(other));
        assertEq(helper, "and unhurt", 20f, mate.getHealth(), EPS);
        assertEq(helper, "another team's hurt", 16f, other.getHealth(), EPS);

        List<Entity> all =
                EsDamage.applyRadial(helper.getLevel(), 4f, origin, 3f, "", List.of(), causer, causer, true, "", true);
        assertTrue(helper, "⭐ with Hit Allies it is: " + all, all.contains(mate));
        assertEq(helper, "and hurt", 16f, mate.getHealth(), EPS);
        helper.succeed();
    }
}
