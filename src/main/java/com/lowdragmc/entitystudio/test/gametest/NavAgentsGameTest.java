package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavAgents;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * An agent is what its body is (doc 50 §4.10 ③, doc 59 §9.4): {@link NavAgents#of} reads the size, the step and
 * the fall from the body, the speeds and the jump from what its mover says, and a body that changes one of them changes
 * what navigation plans for it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class NavAgentsGameTest {

    private NavAgentsGameTest() {}

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAgentIsWhatItsBodyIs(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);

        // the example characters' body, which NavAgent.HUMANOID was written down from by hand
        StudioEntity character = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MoverPrefabs.give(character);
        NavAgent agent = NavAgents.of(character, NavAgent.HUMANOID.capabilities());
        NavAgent humanoid = NavAgent.HUMANOID;
        assertTrue(helper, "a character's agent: " + agent, agent != null);
        assertTrue(
                helper,
                "its size, a character's 0.8 by 1.9: " + agent,
                agent.footprint() == humanoid.footprint()
                        && agent.width16() == humanoid.width16()
                        && agent.height16() == humanoid.height16());
        assertTrue(helper, "its step, the mover's 0.6: " + agent, agent.step16() == humanoid.step16());
        assertTrue(
                helper,
                "its jump, 8.4 a second under 32 — 1.32 high, planned to 1.19: " + agent,
                agent.jump16() == humanoid.jump16());
        assertTrue(
                helper,
                "its fall, three blocks for a body with no safe-fall attribute: " + agent,
                agent.drop16() == humanoid.drop16());
        assertTrue(
                helper,
                "its speeds, walking 4.317, swimming 2.2, climbing 2.4 up and 3 down: " + agent,
                Math.abs(agent.walkSpeed() - 4.317f) < 1.0E-4f
                        && Math.abs(agent.swimSpeed() - 2.2f) < 1.0E-4f
                        && Math.abs(agent.climbUpSpeed() - 2.4f) < 1.0E-4f
                        && Math.abs(agent.climbDownSpeed() - 3f) < 1.0E-4f);
        assertTrue(
                helper,
                "and it can do what it was told it can, no more and no less: " + agent,
                agent.capabilities() == humanoid.capabilities());
        assertTrue(
                helper,
                "its flying speed, its mover's flight settings' 10.9: " + agent,
                Math.abs(agent.flySpeed() - 10.9f) < 1.0E-4f);

        // a body whose shape is wide and steps a whole block
        StudioEntity spider = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(4, 2, 1));
        MoverPrefabs.giveBody(spider, () -> {
            BodyShapeComponent shape = new BodyShapeComponent().standing(1.4f, 0.9f, 0.7f);
            shape.setStepHeight(1.0f, true);
            ESObject root = new ESObject("Spider");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(shape);
            return root;
        });
        NavAgent wide = NavAgents.of(spider, 0);
        assertTrue(
                helper,
                "a shape 1.4 wide stands over two columns, 0.9 high: " + wide,
                wide != null && wide.footprint() == 2 && wide.height16() == 15);
        assertTrue(helper, "and steps the block its shape says: " + wide, wide.step16() == 16);

        // a living host: its own size, and the fall its attribute says
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(6, 2, 5));
        MoverPrefabs.give(pig);
        NavAgent pigs = NavAgents.of(pig, 0);
        assertTrue(
                helper,
                "a pig's agent is a pig's size, 0.9 by 0.9: " + pigs,
                pigs != null && pigs.width16() == 15 && pigs.height16() == 15);
        assertTrue(helper, "and falls its SAFE_FALL_DISTANCE, three: " + pigs, pigs.drop16() == 48);

        Pig unmoved = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 5));
        assertTrue(helper, "a body no mover drives is no agent", NavAgents.of(unmoved, 0) == null);

        character.discard();
        spider.discard();
        pig.discard();
        unmoved.discard();
        helper.succeed();
    }

    /**
     * Change the body and the agent changes with it: a mover that does not climb out of
     * water, one without a swimming mode, a body nothing pulls down, a body twice its size.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAgentChangesWithItsBody(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);

        StudioEntity stays = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        CharacterMovementComponent staysMover = MoverPrefabs.give(stays);
        assertTrue(
                helper,
                "it climbs out onto a bank level with the water at first",
                NavAgents.of(stays, NavAgent.HUMANOID.capabilities()).swimExit16() == NavAgent.SWIM_EXIT);
        staysMover.settings().get(SwimmingSettings.TYPE).outOfWaterSpeed = 0f;
        assertTrue(
                helper,
                "and gets out of water nowhere higher than where it swims when its mover does not climb out",
                NavAgents.of(stays, NavAgent.HUMANOID.capabilities()).swimExit16() == NavAgent.NO_SWIM_EXIT);

        StudioEntity dry = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 1));
        CharacterMovementComponent dryMover = MoverPrefabs.give(dry);
        dryMover.removeMovementMode(MovementModes.SWIMMING);
        assertTrue(
                helper,
                "a mover with no swimming mode says it does not swim: " + dryMover.movementForNavigation(),
                dryMover.movementForNavigation().swimSpeed() == 0f
                        && dryMover.movementForNavigation().climbOutHeight() < 0f);
        NavAgent landbound = NavAgents.of(dry, NavAgent.HUMANOID.capabilities());
        assertTrue(
                helper,
                "and still swims when told it can — at its walking speed, never climbing out: " + landbound,
                landbound.can(NavCapabilities.SWIM)
                        && landbound.swimSpeed() == landbound.walkSpeed()
                        && landbound.swimExit16() == NavAgent.NO_SWIM_EXIT);

        StudioEntity floating = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(5, 2, 1));
        MoverPrefabs.give(floating);
        floating.setNoGravity(true);
        NavAgent weightless = NavAgents.of(floating, NavAgent.HUMANOID.capabilities());
        assertTrue(
                helper,
                "a body nothing pulls down has no jump and no climb out planned: " + weightless,
                weightless.jump16() == 0 && weightless.swimExit16() == NavAgent.NO_SWIM_EXIT);

        Pig big = ESGameTestHelpers.pig(helper, new BlockPos(6, 2, 5));
        MoverPrefabs.give(big);
        big.getAttribute(Attributes.SCALE).setBaseValue(2.0);
        big.refreshDimensions();
        NavAgent twice = NavAgents.of(big, 0);
        assertTrue(
                helper,
                "a pig at twice its size stands over two columns, 1.8 high: " + twice,
                twice.footprint() == 2 && twice.height16() == 29);

        stays.discard();
        dry.discard();
        floating.discard();
        big.discard();
        helper.succeed();
    }

    /**
     * Whatever the mover, it answers for itself (doc 59 §9.4): a mover of its own, no character's, says only how
     * fast it goes; numbers set on the nav mover win over its mover's, and the rest stay its mover's.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAgentMovesAsItsMoverSaysOrAsItsNavMoverIsSet(GameTestHelper helper) {
        ESComponents.register(
                FlyingNavigationGameTest.WyvernMovement.TYPE, FlyingNavigationGameTest.WyvernMovement::new);
        ESGameTestHelpers.buildFloor(helper);

        StudioEntity wyvern = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 4, 1));
        MoverPrefabs.giveBody(wyvern, () -> {
            ESObject root = new ESObject("Wyvern");
            root.addComponent(new FlyingNavigationGameTest.WyvernMovement());
            return root;
        });
        NavAgent own = NavAgents.of(wyvern, 0);
        assertTrue(
                helper,
                "a mover of its own says how fast it goes, its one mode's 8, and nothing more: " + own,
                own != null
                        && own.walkSpeed() == FlyingNavigationGameTest.WyvernMovement.SPEED
                        && own.jump16() == 0
                        && own.flySpeed() == 0f
                        && own.swimExit16() == NavAgent.NO_SWIM_EXIT);

        StudioEntity set = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(4, 2, 1));
        MoverPrefabs.giveBody(set, () -> {
            ESObject root = new ESObject("Set");
            root.addComponent(new CharacterMovementComponent());
            NavMoverComponent nav = new NavMoverComponent();
            nav.setPlannedWalkSpeed(2f);
            nav.setPlannedJumpHeight(0.5f);
            nav.setPlannedFlySpeed(3f);
            root.addComponent(nav);
            return root;
        });
        NavAgent planned = ESEntityRuntime.find(set, NavMoverComponent.class).agent();
        assertTrue(
                helper,
                "walking 2, jumping 0.5 (planned to 6/16) and flying 3 as set on the nav mover: " + planned,
                planned != null && planned.walkSpeed() == 2f && planned.jump16() == 6 && planned.flySpeed() == 3f);
        assertTrue(
                helper,
                "and swimming as its mover says, 2.2: " + planned,
                Math.abs(planned.swimSpeed() - 2.2f) < 1.0E-4f && planned.swimExit16() == NavAgent.SWIM_EXIT);

        wyvern.discard();
        set.discard();
        helper.succeed();
    }

    /**
     * What its mover says is what its modifiers make of its settings: a body its {@code es:move_speed} halves is planned
     * at half its walking speed, and one its {@code es:jump_height_scale} doubles jumps twice as high — 2.64 under 32,
     * planned to 2.51.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAgentMovesAsItsAttributesScaleIt(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        PrefabInstance tree = MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject("Scaled");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new AbilitySystemComponent());
            root.addComponent(new NavMoverComponent());
            return root;
        });
        AbilitySystemComponent system = tree.root().getComponent(AbilitySystemComponent.class);
        NavMoverComponent nav = tree.root().getComponent(NavMoverComponent.class);
        CharacterMovementComponent mover = tree.root().getComponent(CharacterMovementComponent.class);
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.frameThenTick(body);
        }
        NavAgent plain = NavAgents.of(body, 0);
        assertTrue(helper, "planned at its own numbers first: " + plain, plain.jump16() == NavAgent.HUMANOID.jump16());

        system.attributes().addModifier(7, AttributeSets.MOVE_SPEED, ModOp.ADD_BASE, -0.5f);
        system.attributes().addModifier(7, AttributeSets.JUMP_HEIGHT_SCALE, ModOp.ADD_BASE, 1f);
        ESGameTestHelpers.frameThenTick(body);
        NavAgent scaled = NavAgents.of(body, 0);
        assertTrue(
                helper,
                "⭐ half its walking speed: " + plain.walkSpeed() + " then " + scaled.walkSpeed(),
                Math.abs(scaled.walkSpeed() - plain.walkSpeed() * 0.5f) < 1.0E-3f);
        assertTrue(
                helper,
                "⭐ and twice its jump, planned to 2.51: " + scaled,
                scaled.jump16() == (int) Math.floor((2.64f - 2f / 16f) * 16f + 1.0E-3f));
        assertTrue(
                helper,
                "⭐ its nav mover moves it at half speed too: " + nav.getMaxSpeedForNavMovement(),
                Math.abs(nav.getMaxSpeedForNavMovement() - plain.walkSpeed() * 0.5f) < 1.0E-3f);
        assertTrue(
                helper,
                "while the ceiling an animation divides by stays its own: " + mover.maxSpeed(),
                Math.abs(mover.maxSpeed() - plain.walkSpeed()) < 1.0E-3f);
        body.discard();
        helper.succeed();
    }
}
