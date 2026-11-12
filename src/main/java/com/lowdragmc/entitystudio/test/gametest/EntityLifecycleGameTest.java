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
 * <b>When an entity stops existing, what happens to the prefabs it was carrying.</b>
 *
 * <p>The tables that hold those prefabs are static and keyed per level, so getting this wrong is not
 * a visible bug — it is a {@code Level} that is never collected, taking its chunks, its block
 * entities and every entity in it with it, with nothing in a heap dump naming this mod. And the
 * lifecycle half is just as quiet: a component that is never told its entity is gone keeps whatever
 * it had bound, for ever.
 *
 * <p>⚠️ <b>Two orderings, and a test for each.</b> Minecraft ends an entity in two ways and no single
 * hook sees both: killed and discarded set the removal reason and <i>then</i> untrack, so
 * {@code EntityLeaveLevelEvent} catches them on the spot; an unloading chunk untracks first and
 * removes afterwards, so that event arrives while the entity is still alive and only the per-tick
 * sweep can end it. Getting that backwards destroys the trees of a live entity, which is what
 * {@link #anEntityThatIsMerelyUntrackedKeepsItsTrees} is here to stop.
 *
 * <p>These tests exist because none of it was checked end to end. The one test there was called
 * {@code prune} by hand, so it proved the sweep did the right thing and said nothing about whether
 * anything ever called it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class EntityLifecycleGameTest {

    private static final String BATCH = "es_entity_lifecycle";

    /**
     * ⚠️ <b>A batch of its own, containing exactly one test.</b>
     *
     * <p>{@link #unloadingALevelEndsEverythingInIt} really does unload the level it is running in, so
     * anything running beside it loses its trees mid-assertion. GameTest runs batches one after
     * another but the tests <i>within</i> a batch <b>in parallel</b> — so sharing {@link #BATCH} with
     * the others, which is how this was first written, isolates it from nothing.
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
     * <b>Despawning frees the trees in the same call, without waiting for a sweep.</b>
     *
     * <p>The assertion that matters is what is <i>absent</i>: nothing here calls {@code prune}. The
     * only thing between {@code discard()} and the tree being gone is the event, so if the
     * subscription is dropped or the event turns out not to fire on this path, this reddens.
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
     * <b>The sweep has nothing to do when the event already took it.</b>
     *
     * <p>The two are not layered — each is the only one that can see its own ordering — but they do
     * overlap on this one, and they must not both act on it. Releasing a runtime twice would deliver
     * a second {@code onDestroy}, which is exactly where a handle gets closed.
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

        // ⚠️ On THIS entity's own record, not on how many the level holds. The count is level-wide
        // and game tests share a level, so a neighbour of this one appearing or being swept between
        // the two reads moved the number and failed a test that had found nothing wrong — observed,
        // once in two runs. It also says what the comment above says: a second release would deliver
        // a second onDestroy, and that is what is being ruled out.
        assertEq(
                helper,
                "and the sweep did not release it again",
                "[enable, disable, destroy]",
                epitaph.events.toString());
        assertTrue(helper, "its runtime is gone either way", ESEntityRuntime.of(pig) == null);
        helper.succeed();
    }

    /**
     * <b>Killing an entity ends its trees too</b> — not only {@code discard}.
     *
     * <p>Two different removal reasons ({@code KILLED} and {@code DISCARDED}) reaching the same
     * callback. Worth both, because it is the <i>reason</i> that decides which branch of
     * {@code Entity.setRemoved} runs, and only one of them was ever exercised.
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
     * <b>Unloading a level ends everything in it and lets go of the level.</b>
     *
     * <p>The one that guards the expensive failure. {@code LEVELS} holds its key <i>strongly</i>, so
     * a level that stays in it stays in memory whole. Minecraft fires {@code LevelEvent.Unload} on
     * every path that ends a level and on both sides ({@code Minecraft.setLevel},
     * {@code Minecraft.disconnect}, {@code MinecraftServer.stopServer}); what this pins is that our
     * handler does the right thing when it arrives.
     *
     * <p>⚠️ It really does unload this test's own level, which is why it is alone in {@link #ALONE}.
     * The table rebuilds itself on the next tick of anything that still carries a mount, so the damage
     * is bounded to "one tick of no trees" — but only if nothing is asserting during that tick.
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
     * ⚠️⚠️ <b>An entity that stops being tracked but is still alive keeps its trees.</b>
     *
     * <p>The distinction the whole design turns on. {@code EntityLeaveLevelEvent} means "this level's
     * storage stopped tracking it", not "it stopped existing" — an entity that moves into a section
     * whose chunk is not loaded is untracked and perfectly alive, and will be tracked again. Ending
     * its trees there throws away every piece of per-instance runtime state it had (playheads,
     * blueprint variables, the mover's mode) and hands back a rebuilt tree, or a null one.
     *
     * <p>The sweep had this wrong too, and had had it wrong all along: it asked whether the
     * <b>level</b> could still find the id, which is also false for an entity that is only untracked.
     * So walking into an unloaded chunk and back silently reset everything the prefab was doing.
     *
     * <p>Asserted on the <b>identity</b> of the component, because "there is a mover" would be
     * satisfied by a freshly rebuilt one — which is exactly the failure.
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
     * ⚠️⚠️ <b>The sweep's own case: removed while it was already untracked.</b>
     *
     * <p>This is how <b>every entity in an unloading chunk</b> ends, and it is the one ordering the
     * event cannot see. Minecraft untracks the section's entities first — so
     * {@code EntityLeaveLevelEvent} arrives while they are still alive and the {@code isRemoved()}
     * guard correctly declines — and removes them afterwards with {@code UNLOADED_TO_CHUNK}. There is
     * no second event, because {@code PersistentEntitySectionManager} only calls {@code stopTracking}
     * when the section is still accessible.
     *
     * <p>Reproduced here by hand, in that order: move the pig out of every loaded section, then
     * discard it. The event does not fire; the sweep is what ends it.
     *
     * <p>It is here because {@code prune} was otherwise covered by nothing at all — deleting its body
     * outright left all 181 tests green, since every other despawn in the suite goes through the
     * event.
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
     * ⚠️ <b>Ticking an entity after it was removed does not build its trees back.</b>
     *
     * <p>An entity is removed from inside its own tick and the tick list is walked over a snapshot,
     * so a tick can land on a corpse. The mounts attachment is still on it, so the pump would read
     * that, build the whole tree, and put it back in the table for something that no longer exists —
     * where it sits until a sweep notices, holding the entity, holding the level.
     *
     * <p>Found by the audit line the first time this class ran: a pig removed with {@code KILLED},
     * back in the table on the next sweep. Intermittent, because it depends on whether anything ticks
     * the entity again before the sweep.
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
     * An entity that is <b>not</b> carrying anything costs nothing and leaves nothing behind.
     *
     * <p>Every entity in the world goes through the leave handler, so "carries nothing" is the case
     * it is mostly asked about. It must not create a runtime, and it must not create a level entry
     * either — the second one is easy to get wrong by reaching for the level's table before checking
     * whether there is anything to remove.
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
