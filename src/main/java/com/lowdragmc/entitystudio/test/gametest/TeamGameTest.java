package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamAgent;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamAttitude;
import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.combat.AttackActions;
import com.lowdragmc.entitystudio.runtime.combat.AttackExclusion;
import com.lowdragmc.entitystudio.runtime.combat.AttackInfo;
import com.lowdragmc.entitystudio.runtime.combat.EsDamage;
import com.lowdragmc.entitystudio.runtime.combat.EsDamageSource;
import com.lowdragmc.entitystudio.runtime.combat.TeamDamageGate;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.sensing.Sensor;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.withPlayerHealth;

/**
 * <b>Teams on any entity, who may hurt whom, and vanilla's targeting hearing it</b> (doc 52 §4.19.20): Unreal's
 * {@code SetGenericTeamId} / {@code GetTeamAttitudeTowards} ({@link Teams}), Lyra's {@code CanCauseDamage} at every
 * damage's door ({@link TeamDamageGate}), and vanilla's allies question answering for teammates ({@code EntityMixin}).
 *
 * <p>⚠️ Each test its own teams: friendly fire is one table for the server, and a batch runs side by side.
 */
@GameTestHolder(EntityStudio.MODID)
public final class TeamGameTest {

    private static final float EPS = 1e-3f;

    private TeamGameTest() {
    }

    /**
     * ⭐ A vanilla mob put on a team is on it — by its team, its attitude to others, through a save — and put on 255 is on
     * none again, nothing left on it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aVanillaMobPutOnATeamKeepsItThroughASave(GameTestHelper helper) {
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        Pig mate = pig(helper, new BlockPos(3, 2, 1));
        Pig other = pig(helper, new BlockPos(5, 2, 1));
        Pig nobody = pig(helper, new BlockPos(1, 2, 3));
        assertTrue(helper, "on no team to begin with", !Teams.hasTeam(pig)
                && Teams.teamOf(pig) == TeamAgent.NO_TEAM);

        Teams.setGenericTeamId(pig, 201);
        Teams.setGenericTeamId(mate, 201);
        Teams.setGenericTeamId(other, 202);
        assertEq(helper, "⭐ put on team 201", 201, Teams.getGenericTeamId(pig));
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
        assertEq(helper, "⭐ and still on it, saved and loaded", 201, Teams.teamOf(loaded));

        Teams.setGenericTeamId(pig, TeamAgent.NO_TEAM);
        assertTrue(helper, "⭐ put on 255: on none, nothing kept", !Teams.hasTeam(pig)
                && !pig.hasData(ESAttachments.TEAM));
        assertEq(helper, "and neutral to its old teammate", TeamAttitude.NEUTRAL,
                Teams.getTeamAttitudeTowards(pig, mate));
        Teams.setGenericTeamId(mate, 300);
        assertTrue(helper, "past 255 is none too", !Teams.hasTeam(mate));
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Vanilla's targeting leaves a teammate alone</b>, both of its ways: a goal's
     * ({@code TargetingConditions}, and Hurt By Target, which turns on whoever hurt it) and a brain's
     * ({@code Sensor.isEntityAttackable}) — each against a body of another team beside it, which it does take. The
     * teammate's blow lands (friendly fire on), so that Hurt By Target has somebody to turn on and does not.
     *
     * <p>⚠️ All in the tick they are spawned: a body standing outside this small template is in a neighbouring test's
     * ground, which takes its entities away as it finishes. And their clocks put on: Hurt By Target goes by when the
     * last blow came, and a body spawned this tick is at tick 0 — the time it starts from, so a blow then is no news to
     * it, from anybody.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void vanillaTargetingLeavesATeammateAlone(GameTestHelper helper) {
        IronGolem golem = helper.spawnWithNoFreeWill(EntityType.IRON_GOLEM, new BlockPos(1, 2, 1));
        IronGolem mate = helper.spawnWithNoFreeWill(EntityType.IRON_GOLEM, new BlockPos(3, 2, 1));
        IronGolem other = helper.spawnWithNoFreeWill(EntityType.IRON_GOLEM, new BlockPos(5, 2, 1));
        Piglin piglin = helper.spawnWithNoFreeWill(EntityType.PIGLIN, new BlockPos(3, 2, 3));
        Teams.setGenericTeamId(golem, 203);
        Teams.setGenericTeamId(mate, 203);
        Teams.setGenericTeamId(piglin, 203);
        Teams.setGenericTeamId(other, 204);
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

            Teams.setFriendlyFire(203, true);
            float before = mate.getHealth();
            mate.hurt(helper.getLevel().damageSources().mobAttack(golem), 2f);
            other.hurt(helper.getLevel().damageSources().mobAttack(golem), 2f);
            assertTrue(helper, "the teammate's blow landed (friendly fire on): " + mate.getHealth(),
                    mate.getHealth() < before && mate.getLastHurtByMob() == golem);
            assertTrue(helper, "⭐ and it does not turn on its teammate",
                    !new HurtByTargetGoal(mate).canUse());
            assertTrue(helper, "where one of another team does", new HurtByTargetGoal(other).canUse());
        } finally {
            Teams.setFriendlyFire(203, false);
        }
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A teammate takes nothing</b> — from our damage or vanilla's — unless the blow says it hurts allies or the team
     * lets its members hurt each other; another team, and a body on none, are hurt as ever, and hurt back. An attack of
     * ours on what it struck gets through (its sweep decided); vanilla's aiming does not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void damageBetweenTeammatesIsRefusedUnlessSaidOtherwise(GameTestHelper helper) {
        Pig pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        Pig mate = withPlayerHealth(pig(helper, new BlockPos(3, 2, 1)));
        Pig other = withPlayerHealth(pig(helper, new BlockPos(5, 2, 1)));
        Pig nobody = withPlayerHealth(pig(helper, new BlockPos(1, 2, 3)));
        Teams.setGenericTeamId(pig, 205);
        Teams.setGenericTeamId(mate, 205);
        Teams.setGenericTeamId(other, 206);
        try {
            assertEq(helper, "⭐ ours on a teammate: nothing", 0f, EsDamage.apply(mate, 4f, pig, null, ""), EPS);
            assertEq(helper, "its health as it was", 20f, mate.getHealth(), EPS);
            assertTrue(helper, "⭐ vanilla's on a teammate: refused",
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
            Teams.setFriendlyFire(205, true);
            EsDamage.apply(mate, 4f, pig, null, "");
            assertEq(helper, "⭐ friendly fire on: through", 12f, mate.getHealth(), EPS);
            Teams.setFriendlyFire(205, false);
            mate.invulnerableTime = 0;
            assertEq(helper, "and off again: nothing", 0f, EsDamage.apply(mate, 4f, pig, null, ""), EPS);

            var type = EsDamage.type(helper.getLevel(), pig, "");
            EsDamageSource striking = EsDamageSource.builder(type).instigator(pig)
                    .attack(new AttackInfo(pig, null, "Slash", 1, 0, new AttackActions(), true, true)).build();
            assertTrue(helper, "⭐ the hit of an attack that strikes allies gets through",
                    !TeamDamageGate.refuses(striking, mate));
            EsDamageSource struck = EsDamageSource.builder(type).instigator(pig)
                    .attack(new AttackInfo(pig, null, "Slash", 1, 0, new AttackActions(), true)).build();
            assertTrue(helper, "one that does not is refused", TeamDamageGate.refuses(struck, mate));
            EsDamageSource aimed = EsDamageSource.builder(type).instigator(pig)
                    .attack(AttackInfo.vanilla(pig, pig)).build();
            assertTrue(helper, "and vanilla's aiming", TeamDamageGate.refuses(aimed, mate));

            mate.invulnerableTime = 0;
            assertEq(helper, "⭐ an effect's damage from a teammate: nothing", 0f,
                    EsDamage.deal(mate, 4f, EsDamage.effectSource(mate, null, pig)), EPS);
        } finally {
            Teams.setFriendlyFire(205, false);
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
        Teams.setGenericTeamId(pig, 213);
        Teams.setGenericTeamId(mate, 213);
        int[] heard = {0};
        java.util.function.Consumer<net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent> ear =
                event -> {
                    if (event.getEntity() == mate) {
                        heard[0]++;
                    }
                };
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGH, false,
                net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent.class, ear);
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
     * Generic Team Id (their controllers'), they are allies and their blows refused — and the change is marked to go to
     * their clients.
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
        assertEq(helper, "⭐ friends to perception, as Unreal's two NoTeam agents", TeamAttitude.FRIENDLY,
                Teams.attitude(pig, mate));
        assertTrue(helper, "⭐ not allies to vanilla", !pig.isAlliedTo(mate));
        EsDamage.apply(mate, 4f, pig, null, "");
        assertEq(helper, "⭐ and they hurt each other", 16f, mate.getHealth(), EPS);

        Teams.setGenericTeamId(pig, 214);
        Teams.setGenericTeamId(mate, 214);
        assertEq(helper, "put on a team: their controllers'", 214, agent.teamId());
        assertTrue(helper, "and marked to go to its clients",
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
        Teams.setGenericTeamId(pig, 207);
        Teams.setGenericTeamId(mate, 207);
        Teams.setGenericTeamId(other, 208);
        AttackExclusion sweep = new AttackExclusion(pig, false, false, false);
        try {
            assertTrue(helper, "⭐ a teammate left out", sweep.excludes(mate));
            assertTrue(helper, "another team's struck", !sweep.excludes(other));
            assertTrue(helper, "an attack that hits allies strikes it",
                    !new AttackExclusion(pig, false, false, true).excludes(mate));
            Teams.setFriendlyFire(207, true);
            assertTrue(helper, "⭐ friendly fire on: struck", !sweep.excludes(mate));
        } finally {
            Teams.setFriendlyFire(207, false);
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
        Teams.setGenericTeamId(causer, 209);
        Teams.setGenericTeamId(mate, 209);
        Teams.setGenericTeamId(other, 210);

        List<Entity> reached = EsDamage.applyRadial(helper.getLevel(), 4f, origin, 3f, "", List.of(), causer, causer,
                true, "");
        assertTrue(helper, "⭐ the teammate is not among those it reached: " + reached,
                !reached.contains(mate) && reached.contains(other));
        assertEq(helper, "and unhurt", 20f, mate.getHealth(), EPS);
        assertEq(helper, "another team's hurt", 16f, other.getHealth(), EPS);

        List<Entity> all = EsDamage.applyRadial(helper.getLevel(), 4f, origin, 3f, "", List.of(), causer, causer,
                true, "", true);
        assertTrue(helper, "⭐ with Hit Allies it is: " + all, all.contains(mate));
        assertEq(helper, "and hurt", 16f, mate.getHealth(), EPS);
        helper.succeed();
    }
}
