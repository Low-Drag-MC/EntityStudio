package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.Stance;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavAgents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>An agent is what its body is</b> (doc 50 §4.10 ③): {@link NavAgents#of} reads the size, the step, the jump, the
 * fall and the speeds from where the body and its mover keep them, and a body that changes one of them changes what
 * navigation plans for it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class NavAgentsGameTest {

    private NavAgentsGameTest() {
    }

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
        assertTrue(helper, "its size, a character's 0.8 by 1.9: " + agent, agent.footprint() == humanoid.footprint()
                && agent.width16() == humanoid.width16() && agent.height16() == humanoid.height16());
        assertTrue(helper, "its step, the mover's 0.6: " + agent, agent.step16() == humanoid.step16());
        assertTrue(helper, "its jump, 8.4 a second under 32 — 1.32 high, planned to 1.19: " + agent,
                agent.jump16() == humanoid.jump16());
        assertTrue(helper, "its fall, three blocks for a body with no safe-fall attribute: " + agent,
                agent.drop16() == humanoid.drop16());
        assertTrue(helper, "its speeds, walking 4.317, swimming 2.2, climbing 2.4 up and 3 down: " + agent,
                Math.abs(agent.walkSpeed() - 4.317f) < 1.0E-4f && Math.abs(agent.swimSpeed() - 2.2f) < 1.0E-4f
                        && Math.abs(agent.climbUpSpeed() - 2.4f) < 1.0E-4f && Math.abs(agent.climbDownSpeed() - 3f) < 1.0E-4f);
        assertTrue(helper, "and it swims and climbs, its mover having the modes: " + agent,
                agent.can(NavCapabilities.SWIM) && agent.can(NavCapabilities.CLIMB));

        // a body whose shape is wide and steps a whole block
        StudioEntity spider = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(4, 2, 1));
        MoverPrefabs.giveBody(spider, () -> {
            BodyShapeComponent shape = new BodyShapeComponent().set(Stance.STANDING, 1.4f, 0.9f, 0.7f);
            shape.setStepHeight(1.0f, true);
            ESObject root = new ESObject("Spider");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(shape);
            return root;
        });
        NavAgent wide = NavAgents.of(spider, 0);
        assertTrue(helper, "a shape 1.4 wide stands over two columns, 0.9 high: " + wide,
                wide != null && wide.footprint() == 2 && wide.height16() == 15);
        assertTrue(helper, "and steps the block its shape says: " + wide, wide.step16() == 16);

        // a living host: its own size, and the fall its attribute says
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(6, 2, 5));
        MoverPrefabs.give(pig);
        NavAgent pigs = NavAgents.of(pig, 0);
        assertTrue(helper, "a pig's agent is a pig's size, 0.9 by 0.9: " + pigs,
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
     * <b>Change the body and the agent changes with it</b> (G3a review N4, N9): a mover that does not climb out of
     * water, one without a swimming mode, a body nothing pulls down, a body twice its size.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAgentChangesWithItsBody(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);

        StudioEntity stays = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        CharacterMovementComponent staysMover = MoverPrefabs.give(stays);
        assertTrue(helper, "it climbs out onto a bank level with the water at first",
                NavAgents.of(stays, NavAgent.HUMANOID.capabilities()).swimExit16() == NavAgent.SWIM_EXIT);
        staysMover.settings().get(SwimmingSettings.TYPE).outOfWaterSpeed = 0f;
        assertTrue(helper, "and gets out of water nowhere higher than where it swims when its mover does not climb out",
                NavAgents.of(stays, NavAgent.HUMANOID.capabilities()).swimExit16() == NavAgent.NO_SWIM_EXIT);

        StudioEntity dry = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 1));
        CharacterMovementComponent dryMover = MoverPrefabs.give(dry);
        dryMover.removeMovementMode(MovementModes.SWIMMING);
        NavAgent landbound = NavAgents.of(dry, NavAgent.HUMANOID.capabilities());
        assertTrue(helper, "a mover with no swimming mode does not swim: " + landbound,
                !landbound.can(NavCapabilities.SWIM) && landbound.can(NavCapabilities.CLIMB));

        StudioEntity floating = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(5, 2, 1));
        MoverPrefabs.give(floating);
        floating.setNoGravity(true);
        NavAgent weightless = NavAgents.of(floating, NavAgent.HUMANOID.capabilities());
        assertTrue(helper, "a body nothing pulls down has no jump and no climb out planned: " + weightless,
                weightless.jump16() == 0 && weightless.swimExit16() == NavAgent.NO_SWIM_EXIT);

        Pig big = ESGameTestHelpers.pig(helper, new BlockPos(6, 2, 5));
        MoverPrefabs.give(big);
        big.getAttribute(Attributes.SCALE).setBaseValue(2.0);
        big.refreshDimensions();
        NavAgent twice = NavAgents.of(big, 0);
        assertTrue(helper, "a pig at twice its size stands over two columns, 1.8 high: " + twice,
                twice.footprint() == 2 && twice.height16() == 29);

        stays.discard();
        dry.discard();
        floating.discard();
        big.discard();
        helper.succeed();
    }
}
