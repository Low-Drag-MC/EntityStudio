package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * When an entity stops existing, what happens to the prefabs it was carrying.
 *
 * <p>The tables that hold those prefabs are static and keyed per level, so a mistake here is not a visible bug but a
 * {@code Level} that is never collected, with its chunks, block entities and entities, and nothing in a heap dump
 * naming this mod. The lifecycle half is as quiet: a component never told its entity is gone keeps whatever it had
 * bound, for ever.
 *
 * <p>Two orderings, and a test for each. Minecraft ends an entity in two ways and no single hook sees both: killed and
 * discarded set the removal reason and then untrack, so {@code EntityLeaveLevelEvent} catches them on the spot; an
 * unloading chunk untracks first and removes afterwards, so that event arrives while the entity is still alive and
 * only the per-tick sweep can end it. Getting that backwards destroys the trees of a live entity, which
 * {@link #anEntityThatIsMerelyUntrackedKeepsItsTrees} guards.
 *
 * <p>The one test before these called {@code prune} by hand, so it proved the sweep right and said nothing about
 * whether anything ever called it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class EntityLifecycleGameTest {

    private static final String BATCH = "es_entity_lifecycle";

    /**
     * A batch of its own with exactly one test: {@link #unloadingALevelEndsEverythingInIt} really unloads the level it
     * runs in, so anything running beside it loses its trees mid-assertion. GameTest runs batches one after another but
     * the tests within a batch in parallel, so sharing {@link #BATCH} would isolate it from nothing.
     */
    private static final String ALONE = "es_level_unload";

    private EntityLifecycleGameTest() {}

    private static ComponentSwitchGameTest.Epitaph carried(GameTestHelper helper, Pig pig) {
        ESComponents.register(ComponentSwitchGameTest.Epitaph.TYPE, ComponentSwitchGameTest.Epitaph::new);
        var tree = MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject("body");
            root.addComponent(new ComponentSwitchGameTest.Epitaph());
            return root;
        });
        assertTrue(helper, "the tree built", tree != null);
        var epitaph = tree.root().getComponent(ComponentSwitchGameTest.Epitaph.class);
        assertEq(helper, "and it is running", "[enable]", epitaph.events.toString());
        return epitaph;
    }

    /**
     * Despawning frees the trees in the same call, without waiting for a sweep. What matters is what is absent: nothing
     * here calls {@code prune}, so the event is the only thing between {@code discard()} and the tree being gone, and a
     * dropped subscription or an event that does not fire on this path reddens it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void despawningFreesTheTreesImmediately(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var epitaph = carried(helper, pig);
        int before = ESLevelRuntime.activeCount(helper.getLevel());

        pig.discard();

        assertEq(
                helper,
                "stopped, then ended — in the same call as the removal",
                "[enable, disable, destroy]",
                epitaph.events.toString());
        assertTrue(helper, "and the runtime is gone", ESEntityRuntime.of(pig) == null);
        assertEq(
                helper,
                "and the level is holding one fewer",
                before - 1,
                ESLevelRuntime.activeCount(helper.getLevel()));
        helper.succeed();
    }

    /**
     * The sweep has nothing to do when the event already took it. The two are not layered (each is the only one that
     * sees its own ordering) but they overlap on this one and must not both act: releasing a runtime twice would
     * deliver a second {@code onDestroy}, which is where a handle gets closed.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theSweepHasNothingToDoWhenTheEventAlreadyTookIt(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var epitaph = carried(helper, pig);

        pig.discard();
        assertEq(helper, "the event released it, once", "[enable, disable, destroy]", epitaph.events.toString());
        ESLevelRuntime.prune(helper.getLevel());

        // On this entity's own record, not the level's count: game tests share a level, so a neighbour appearing or
        // being swept between two reads moved the count and failed this test once in two runs. A second release would
        // show here as a second destroy.
        assertEq(
                helper,
                "and the sweep did not release it again",
                "[enable, disable, destroy]",
                epitaph.events.toString());
        assertTrue(helper, "its runtime is gone either way", ESEntityRuntime.of(pig) == null);
        helper.succeed();
    }

    /**
     * Killing an entity ends its trees too, not only {@code discard}: the removal reason decides which branch of
     * {@code Entity.setRemoved} runs, and only one of the two had been exercised.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void killingAnEntityEndsItsTreesToo(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var epitaph = carried(helper, pig);

        pig.remove(Entity.RemovalReason.KILLED);

        assertEq(helper, "killed is finished with too", "[enable, disable, destroy]", epitaph.events.toString());
        assertTrue(helper, "and its runtime is gone", ESEntityRuntime.of(pig) == null);
        helper.succeed();
    }

    /**
     * Unloading a level ends everything in it and lets go of the level: the expensive failure, since {@code LEVELS}
     * holds its key strongly and a level left in it stays in memory whole. Minecraft fires {@code LevelEvent.Unload} on
     * every path that ends a level and on both sides ({@code Minecraft.setLevel}, {@code Minecraft.disconnect},
     * {@code MinecraftServer.stopServer}); this pins that our handler does the right thing when it arrives.
     *
     * <p>It really unloads this test's own level, hence {@link #ALONE}. The table rebuilds on the next tick of anything
     * still carrying a mount, so the damage is one tick of no trees, as long as nothing is asserting during it.
     */
    @GameTest(template = "empty", batch = ALONE)
    @PrefixGameTestTemplate(false)
    public static void unloadingALevelEndsEverythingInIt(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var epitaph = carried(helper, pig);
        int levelsBefore = ESLevelRuntime.activeLevelCount();
        assertTrue(helper, "this level is being tracked", levelsBefore > 0);
        assertTrue(helper, "and it holds the pig's trees", ESLevelRuntime.activeCount(helper.getLevel()) > 0);

        ESLevelRuntime.unload(helper.getLevel());

        assertEq(helper, "everything in it was told", "[enable, disable, destroy]", epitaph.events.toString());
        assertEq(helper, "the level holds nothing", 0, ESLevelRuntime.activeCount(helper.getLevel()));
        assertEq(
                helper,
                "and the level itself is no longer held — this is the one that would " + "retain a whole world",
                levelsBefore - 1,
                ESLevelRuntime.activeLevelCount());
        helper.succeed();
    }

    /**
     * An entity that stops being tracked but is still alive keeps its trees: the distinction the design turns on.
     * {@code EntityLeaveLevelEvent} means "this level's storage stopped tracking it", not "it stopped existing"; an
     * entity that moves into a section whose chunk is not loaded is untracked, alive, and will be tracked again. Ending
     * its trees there throws away its per-instance runtime state (playheads, blueprint variables, the mover's mode) and
     * hands back a rebuilt tree, or none.
     *
     * <p>The sweep once had this wrong too: it asked whether the level could still find the id, which is also false for
     * an entity that is only untracked, so walking into an unloaded chunk and back silently reset the prefab.
     *
     * <p>Asserted on the identity of the runtime, because "there is one" would be satisfied by a rebuilt one, which is
     * the failure.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEntityThatIsMerelyUntrackedKeepsItsTrees(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var epitaph = carried(helper, pig);
        var runtime = ESEntityRuntime.of(pig);
        assertTrue(helper, "it has a runtime to begin with", runtime != null);

        // far enough to leave every loaded section behind, without being removed
        pig.setPos(pig.getX(), pig.getY(), pig.getZ() + 4096.0);
        ESLevelRuntime.prune(helper.getLevel());

        assertTrue(helper, "it is alive", !pig.isRemoved());
        assertEq(helper, "so nothing ended it", "[enable]", epitaph.events.toString());
        assertTrue(helper, "and it is the same runtime, not a rebuilt one", ESEntityRuntime.of(pig) == runtime);
        helper.succeed();
    }

    /**
     * The sweep's own case: removed while already untracked. This is how every entity in an unloading chunk ends, and
     * the one ordering the event cannot see: Minecraft untracks the section's entities first (so
     * {@code EntityLeaveLevelEvent} arrives while they are alive and the {@code isRemoved()} guard declines), then
     * removes them with {@code UNLOADED_TO_CHUNK}. No second event follows, because
     * {@code PersistentEntitySectionManager} only calls {@code stopTracking} while the section is still accessible.
     * Reproduced by hand in that order.
     *
     * <p>Every other despawn in the suite goes through the event, so without this test deleting {@code prune}'s body
     * outright left the whole suite green.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEntityRemovedWhileAlreadyUntrackedIsEndedByTheSweep(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var epitaph = carried(helper, pig);

        pig.setPos(pig.getX(), pig.getY(), pig.getZ() + 4096.0);
        pig.discard();

        assertTrue(helper, "it is removed", pig.isRemoved());
        assertTrue(
                helper,
                "and the event could not see it — it was untracked before it was removed, " + "so nothing fired",
                ESEntityRuntime.of(pig) != null);
        assertEq(helper, "so nothing has ended it yet", "[enable]", epitaph.events.toString());

        ESLevelRuntime.prune(helper.getLevel());

        assertEq(helper, "the sweep is what ends these", "[enable, disable, destroy]", epitaph.events.toString());
        assertTrue(helper, "and its runtime is gone", ESEntityRuntime.of(pig) == null);
        helper.succeed();
    }

    /**
     * Ticking an entity after it was removed does not build its trees back. An entity is removed from inside its own
     * tick and the tick list is walked over a snapshot, so a tick can land on a corpse. The mounts attachment is still
     * on it, so the pump would build the tree and put it back in the table, holding the entity and the level until a
     * sweep notices. It happened: a pig removed with {@code KILLED} was back in the table on the next sweep,
     * intermittently, depending on whether anything ticked it again before the sweep.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void tickingARemovedEntityDoesNotResurrectItsTrees(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var epitaph = carried(helper, pig);

        pig.discard();
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);

        assertTrue(helper, "still gone", ESEntityRuntime.of(pig) == null);
        assertEq(helper, "and it was ended exactly once", "[enable, disable, destroy]", epitaph.events.toString());
        helper.succeed();
    }

    /**
     * An entity carrying nothing costs nothing and leaves nothing behind. Every entity in the world goes through the
     * leave handler, so this is the case it is mostly asked about. It must create neither a runtime nor a level entry;
     * the second is easy to get wrong by reaching for the level's table before checking there is anything to remove.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEntityCarryingNothingLeavesNothingBehind(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig bare = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2));
        ESGameTestHelpers.tick(bare);
        int before = ESLevelRuntime.activeCount(helper.getLevel());

        bare.discard();

        assertEq(
                helper,
                "nothing was tracked, so nothing was freed",
                before,
                ESLevelRuntime.activeCount(helper.getLevel()));
        assertTrue(helper, "and it never had a runtime", ESEntityRuntime.of(bare) == null);
        helper.succeed();
    }
}
