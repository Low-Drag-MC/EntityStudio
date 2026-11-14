package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionStats;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>{@code /es collision stats} counts what it says</b> (doc 41 §13.3), and a volume remembers when
 * it last began an overlap — what F3+B flashes on.
 *
 * <p>By differences: the collision world is the level's, and the other scenes of a run have volumes
 * in it too. A difference taken inside one synchronous test body is this scene's alone.
 */
@GameTestHolder(EntityStudio.MODID)
public final class CollisionStatsGameTest {

    private CollisionStatsGameTest() {}

    private static final String BATCH = "collision_stats";

    private static ESObject part(String name, ColliderComponent volume) {
        ESObject object = new ESObject(name);
        object.addComponent(volume);
        return object;
    }

    /** Three volumes on one body: one live, one live and noticing overlaps, one switched off. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theCensusCountsVolumesByState(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionChannels.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(3, 2, 3));
        CollisionWorld world = CollisionWorld.of(pig.level());
        CollisionWorld.Census before = world.census();
        var tree = MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject("Counted");
            root.addChild(part("Live", ColliderComponent.hurtBox(EsShape.sphere(0.3f))));
            root.addChild(part("Noticing", ColliderComponent.trigger(EsShape.sphere(0.3f))));
            ColliderComponent off = ColliderComponent.hurtBox(EsShape.sphere(0.3f));
            off.setCollisionEnabled(false);
            root.addChild(part("Off", off));
            return root;
        });
        assertTrue(helper, "the body was built", tree != null);
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        CollisionWorld.Census after = world.census();

        assertEq(helper, "three more volumes", 3, after.volumes() - before.volumes());
        assertEq(helper, "two of them in the world", 2, after.inWorld() - before.inWorld());
        assertEq(helper, "one noticing overlaps", 1, after.withOverlapEvents() - before.withOverlapEvents());
        assertEq(helper, "one switched off", 1, after.off() - before.off());
        assertTrue(
                helper,
                "and the command reads out this level's server world",
                CollisionStats.report().stream()
                        .anyMatch(line -> line.startsWith(
                                "[server] " + pig.level().dimension().location())));

        pig.discard();
        assertEq(
                helper,
                "a body that goes takes its volumes out of the count",
                before.volumes(),
                world.census().volumes());
        helper.succeed();
    }

    /**
     * A body carrying a lit blade walks into a trigger: <b>both</b> volumes of the pair remember the tick
     * — the one that found it and the one it was mirrored into, which will never find it on its own —
     * and the level's last tick counted a begun overlap and the work that found it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBegunOverlapIsCountedAndMarked(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionChannels.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig carrier = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 3));
        ColliderComponent trigger = ColliderGameTest.mounted(helper, carrier, c -> {
            c.setProfile(CollisionProfiles.TRIGGER);
            c.setGenerateOverlapEvents(true);
            c.shape().radius = 0.8f;
            c.offset().set(0f, 3f, 0f);
        });
        ESGameTestHelpers.tick(carrier);
        ESGameTestHelpers.tick(carrier);
        assertTrue(helper, "nothing has come in yet", trigger.overlapBeganAt() == Long.MIN_VALUE);

        // Three blocks up, where the carrier's own box is not and no other scene reaches
        Pig walker = ESGameTestHelpers.pig(helper, new BlockPos(5, 2, 3));
        walker.setNoGravity(true);
        ColliderComponent blade = ColliderGameTest.mounted(helper, walker, c -> {
            c.setProfile(CollisionProfiles.ATTACK_VOLUME);
            c.setCollisionEnabled(true);
            c.setGenerateOverlapEvents(true);
            c.shape().radius = 0.3f;
            c.offset().set(0f, 3f, 0f);
        });
        ESGameTestHelpers.tick(walker);
        assertTrue(
                helper,
                "the blade is lit and has found nothing",
                blade.isInWorld() && blade.overlapBeganAt() == Long.MIN_VALUE);
        var at = trigger.worldPositionAbsolute();
        walker.setPos(at.x, walker.getY() + at.y - blade.worldPositionAbsolute().y, at.z);
        // the walker's tick places the blade and asks what it meets: the blade opens the pair, and the
        // trigger — which will not find it again, the pair being open — only has it mirrored in
        ESGameTestHelpers.tick(walker);
        long now = walker.level().getGameTime();
        assertEq(helper, "the blade marks the tick it came in", now, blade.overlapBeganAt());
        assertEq(helper, "and so does the trigger the pair was mirrored into", now, trigger.overlapBeganAt());
        // Unreal's IsOverlappingComponent, from both sides of the one pair
        assertTrue(helper, "the blade is overlapping the trigger", blade.isOverlapping(trigger));
        assertTrue(helper, "and the trigger the blade", trigger.isOverlapping(blade));

        helper.runAfterDelay(1, () -> {
            CollisionStats.Tick last = CollisionStats.last(carrier.level());
            assertTrue(
                    helper,
                    "the level's last tick counted a begun overlap, a query, a body scan and a " + "placing: " + last,
                    last.overlapsBegun() >= 1
                            && last.queries() >= 1
                            && last.bodyScans() >= 1
                            && last.transforms() >= 1);
            helper.succeed();
        });
    }
}
