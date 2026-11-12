package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavArea;
import com.lowdragmc.entitystudio.core.navigation.NavAreas;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.core.navigation.NavCapability;
import com.lowdragmc.entitystudio.core.navigation.NavCell;
import com.lowdragmc.entitystudio.core.navigation.NavPathQuery;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilter;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.runtime.navigation.NavBlockTable;
import com.lowdragmc.entitystudio.runtime.navigation.NavInvoker;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>Ground an add-on adds</b> (doc 50 §5.10): an area registered from Java, given to a block by its tag — the
 * dev-only data file {@code entitystudio:nav_area/gametest_mire}, magenta glazed terracotta — and needing a capability
 * the add-on registered too. What the cells say, what the search does with it by body and by filter, and the body's
 * capabilities on its nav mover, ticked and saved.
 *
 * <p>⚠️ Registered by the test, not as the class loads: NeoForge loads every {@code @GameTestHolder} in every dev run
 * — a dev client's too — and the mire would be in every dev world. Registered after the block table is built, as an
 * add-on registering late is: its tag is read when the table is built again, which the test does.
 */
@GameTestHolder(EntityStudio.MODID)
public final class NavAreaGameTest {

    private static final String WADE_ID = "entitystudio:gametest_wade";
    private static final String MIRE_ID = "entitystudio:gametest_mire";

    private NavAreaGameTest() {}

    /** What a body needs to cross the mire. */
    private static NavCapability wade() {
        return NavCapabilities.register(WADE_ID);
    }

    /** Five times the time to cross, for a body that wades at all. */
    private static NavArea mire() {
        return NavAreas.register(
                NavArea.builder(MIRE_ID).cost(5f).priority(30).requires(wade()).color(0x8040A0));
    }

    private static Vec3 at(GameTestHelper helper, double x, double y, double z) {
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        return new Vec3(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
    }

    private static long cell(GameTestHelper helper, NavigationSystem system, BlockPos relative) {
        BlockPos at = helper.absolutePos(relative);
        NavSection section = system.section(at.getX() >> 4, at.getY() >> 4, at.getZ() >> 4);
        int found = section == null ? -1 : section.find(at.getX() & 15, at.getY() & 15, at.getZ() & 15);
        return found < 0 ? 0L : section.cell(found);
    }

    /**
     * ⭐ <b>A strip of mire across a field</b>, the only way over: ordinary ground until the block table is built again
     * after the area is registered; then never for a body that cannot wade, whatever the filter; at five times the time
     * for one that can, unless its filter says otherwise or keeps it out.
     *
     * <p>⚠️ Building the table again marks every level's sections stale: the only other test in this batch builds no
     * navigation, and batches run one after another. Magenta glazed terracotta stays mire for the rest of the run —
     * nothing else stands on it.
     */
    @GameTest(template = "nav_area", batch = "navigation_areas", timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void anAddOnsGroundIsWhatItsTagAndItsAreaSay(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int x = 2; x <= 29; x++) {
            for (int z = 2; z <= 29; z++) {
                helper.setBlock(new BlockPos(x, 1, z), x == 15 ? Blocks.MAGENTA_GLAZED_TERRACOTTA : Blocks.STONE);
            }
        }
        // a second run in the same game finds it registered, and the table already read its tag
        boolean late = NavAreas.byId(MIRE_ID) == null;
        NavArea mire = mire();
        NavAgent wader =
                NavAgent.HUMANOID.withCapabilities(NavAgent.HUMANOID.capabilities() | NavCapabilities.bits(wade()));
        NavigationSystem system = NavigationSystem.of(level);
        Vec3 centre = at(helper, 16, 4, 16);
        long deadline = level.getGameTime() + 880;
        NavInvoker invoker = NavInvoker.following(() -> centre, 40, 64, () -> level.getGameTime() < deadline);
        system.addInvoker(invoker);
        Vec3 west = at(helper, 8.5, 2, 16.5);
        Vec3 east = at(helper, 22.5, 2, 16.5);
        BlockPos strip = new BlockPos(15, 2, 16);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(system.isSettled(), "still building"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            NavBlockTable.tagOf(mire)
                                    .location()
                                    .toString()
                                    .equals("entitystudio:nav_area/gametest_mire"),
                            "the area's tag: " + NavBlockTable.tagOf(mire));
                    if (late) {
                        long before = cell(helper, system, strip);
                        helper.assertTrue(
                                before != 0L && NavCell.area(before) == NavAreas.DEFAULT.index(),
                                "registered after the block table was built: its tag is not read yet");
                    }
                    NavBlockTable.rebuild();
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(system.isSettled(), "rebuilding after the block table");
                    long onMire = cell(helper, system, strip);
                    helper.assertTrue(
                            onMire != 0L && NavCell.area(onMire) == mire.index(),
                            "standing on the tagged block is the mire, the table built again: "
                                    + (onMire == 0L
                                            ? "no cell"
                                            : NavAreas.byIndex(NavCell.area(onMire))
                                                    .id()));
                })
                .thenExecute(() -> {
                    long beside = cell(helper, system, new BlockPos(14, 2, 16));
                    helper.assertTrue(
                            beside != 0L && NavCell.area(beside) == NavAreas.DEFAULT.index(),
                            "the ground beside it is not: an area given to a block is where a body stands on it");

                    NavQueryFilter free =
                            NavQueryFilter.defaults().toBuilder().cost(mire, 1f).build();
                    NavPathfinder.Result stuck = system.findPathSync(
                            NavPathQuery.of(NavAgent.HUMANOID, west.x, west.y, west.z, east.x, east.y, east.z)
                                    .withFilter(free));
                    helper.assertTrue(
                            stuck.status() == NavPathfinder.Status.PARTIAL,
                            "a body that cannot wade stays this side, even with a filter that makes it free: "
                                    + stuck.status());

                    NavPathfinder.Result waded =
                            system.findPathSync(NavPathQuery.of(wader, west.x, west.y, west.z, east.x, east.y, east.z));
                    helper.assertTrue(
                            waded.status() == NavPathfinder.Status.SUCCESS,
                            "a body that wades crosses: " + waded.status());
                    NavPathfinder.Result cheap =
                            system.findPathSync(NavPathQuery.of(wader, west.x, west.y, west.z, east.x, east.y, east.z)
                                    .withFilter(free));
                    helper.assertTrue(
                            cheap.status() == NavPathfinder.Status.SUCCESS, "and with it free: " + cheap.status());
                    float block = 20f / wader.walkSpeed();
                    helper.assertTrue(
                            waded.path().cost() > cheap.path().cost() + 3.5f * block,
                            "the mire's own cost is paid, four blocks' time more: "
                                    + waded.path().cost() + " against "
                                    + cheap.path().cost());

                    NavQueryFilter kept =
                            NavQueryFilter.defaults().toBuilder().exclude(mire).build();
                    NavPathfinder.Result out =
                            system.findPathSync(NavPathQuery.of(wader, west.x, west.y, west.z, east.x, east.y, east.z)
                                    .withFilter(kept));
                    helper.assertTrue(
                            out.status() == NavPathfinder.Status.PARTIAL,
                            "and a filter that excludes it keeps even a wader out: " + out.status());
                    system.removeInvoker(invoker);
                })
                .thenSucceed();
    }

    /**
     * <b>A body's capabilities are its nav mover's checkboxes</b>, one per registered capability: an add-on's is ticked
     * the way swimming is, saved by id, and an id nothing registered is kept and gives nothing.
     */
    @GameTest(template = "empty", batch = "navigation_areas")
    @PrefixGameTestTemplate(false)
    public static void aBodysCapabilitiesAreSavedById(GameTestHelper helper) {
        NavCapability wade = wade();
        NavMoverComponent mover = new NavMoverComponent();
        helper.assertTrue(
                mover.hasCapability(NavCapabilities.PASS_DOORS)
                        && mover.hasCapability(NavCapabilities.SWIM)
                        && mover.hasCapability(NavCapabilities.CLIMB)
                        && !mover.hasCapability(NavCapabilities.OPEN_DOORS)
                        && !mover.hasCapability(wade),
                "vanilla's ground navigation by default: passes doors, swims, climbs, opens nothing");
        mover.setCapability(wade, true);
        mover.setCapability(NavCapabilities.SWIM, false);
        helper.assertTrue(
                mover.capabilities() == NavCapabilities.bits(NavCapabilities.PASS_DOORS, NavCapabilities.CLIMB, wade),
                "its bits are what is ticked: " + Integer.toBinaryString(mover.capabilities()));

        CompoundTag saved = mover.serialize();
        helper.assertTrue(saved.contains("capabilities", Tag.TAG_LIST), "saved as a list: " + saved);
        ListTag ids = saved.getList("capabilities", Tag.TAG_STRING);
        helper.assertTrue(
                ids.contains(StringTag.valueOf(wade.id()))
                        && !ids.contains(StringTag.valueOf(NavCapabilities.SWIM.id())),
                "by id: " + ids);
        ids.add(StringTag.valueOf("othermod:wings"));
        NavMoverComponent loaded = new NavMoverComponent();
        loaded.deserialize(saved);
        helper.assertTrue(
                loaded.hasCapability(wade)
                        && !loaded.hasCapability(NavCapabilities.SWIM)
                        && loaded.hasCapability(NavCapabilities.CLIMB),
                "read back as ticked");
        helper.assertTrue(
                loaded.capabilities() == mover.capabilities(),
                "an id nothing registered gives nothing: " + Integer.toBinaryString(loaded.capabilities()));
        helper.assertTrue(
                loaded.serialize()
                        .getList("capabilities", Tag.TAG_STRING)
                        .contains(StringTag.valueOf("othermod:wings")),
                "and is kept, not dropped");

        ESObject body = new ESObject("Body");
        body.addComponent(loaded);
        NavMoverComponent copied = body.copy().getComponent(NavMoverComponent.class);
        helper.assertTrue(copied != null && copied != loaded && copied.hasCapability(wade), "a copy has them too");
        copied.setCapability(wade, false);
        helper.assertTrue(loaded.hasCapability(wade), "its own set: unticking the copy's leaves the original's");
        helper.succeed();
    }
}
