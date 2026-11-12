package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavArea;
import com.lowdragmc.entitystudio.core.navigation.NavAreaName;
import com.lowdragmc.entitystudio.core.navigation.NavAreas;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.core.navigation.NavCell;
import com.lowdragmc.entitystudio.core.navigation.NavModifier;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavPathQuery;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilter;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavInvoker;
import com.lowdragmc.entitystudio.runtime.navigation.NavModifierComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.Locale;
import java.util.function.IntPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Boxes that change the ground's area, in a level</b> (doc 60 §3.1): a {@code nav_modifier} on a body, moved, changed
 * and taken away; one from Java and the filters over it; a body that is a dynamic obstacle; a flyer and the air a box
 * of Null closes. A field of stone at y 1 over x, z 2..29 of the {@code nav_area} template — walked at y 2.
 */
@GameTestHolder(EntityStudio.MODID)
public final class NavModifierGameTest {

    private static final String BATCH = "navigation_modifiers";
    private static final NavAgent FLYER = NavAgent.of(
                    0.6f, 0.6f, 0.5f, 0f, 3f, 4f, 2f, 2f, 2f, NavCapabilities.bits(NavCapabilities.FLY))
            .withFlySpeed(6f);

    private NavModifierGameTest() {}

    private static void field(GameTestHelper helper) {
        for (int x = 2; x <= 29; x++) {
            for (int z = 2; z <= 29; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
    }

    private static Vec3 at(GameTestHelper helper, double x, double y, double z) {
        return helper.absoluteVec(new Vec3(x, y, z));
    }

    /** Navigation built round the template's middle until the test's time is up. */
    private static NavigationSystem built(GameTestHelper helper, int ticks) {
        ServerLevel level = helper.getLevel();
        NavigationSystem system = NavigationSystem.of(level);
        Vec3 centre = at(helper, 16, 4, 16);
        long deadline = level.getGameTime() + ticks;
        system.addInvoker(NavInvoker.following(() -> centre, 40, 64, () -> level.getGameTime() < deadline));
        return system;
    }

    /** The area of the cell whose feet are in {@code relative}; −1 for none, or none built. */
    private static int area(GameTestHelper helper, NavigationSystem system, int x, int y, int z) {
        BlockPos at = helper.absolutePos(new BlockPos(x, y, z));
        NavSection section = system.section(at.getX() >> 4, at.getY() >> 4, at.getZ() >> 4);
        int found = section == null ? -1 : section.find(at.getX() & 15, at.getY() & 15, at.getZ() & 15);
        return found < 0 ? -1 : NavCell.area(section.cell(found));
    }

    private static void assertArea(
            GameTestHelper helper, NavigationSystem system, int x, int z, NavArea area, String why) {
        int found = area(helper, system, x, 2, z);
        helper.assertTrue(
                system.isSettled() && found == area.index(),
                why + ": " + (found < 0 ? "no cell" : NavAreas.byIndex(found).id()));
    }

    /** Across the field at z 16.5, west to east. */
    private static NavPathfinder.Result across(
            GameTestHelper helper, NavigationSystem system, @Nullable NavQueryFilter filter) {
        Vec3 west = at(helper, 6.5, 2, 16.5);
        Vec3 east = at(helper, 26.5, 2, 16.5);
        NavPathQuery query = NavPathQuery.of(NavAgent.HUMANOID, west.x, west.y, west.z, east.x, east.y, east.z);
        return system.findPathSync(filter == null ? query : query.withFilter(filter));
    }

    /**
     * Whether every place along {@code path} — sampled a tenth of a block apart — that is over columns x0..x1 of the
     * template is over a row {@code row} accepts, and at least one is.
     */
    private static boolean crossesOnly(
            GameTestHelper helper, @Nullable NavPath path, int x0, int x1, IntPredicate row) {
        if (path == null) {
            return false;
        }
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        boolean crossed = false;
        for (int i = 1; i < path.size(); i++) {
            double length = Math.hypot(path.x(i) - path.x(i - 1), path.z(i) - path.z(i - 1));
            int steps = Math.max(1, (int) Math.ceil(length / 0.1));
            for (int s = 0; s <= steps; s++) {
                double t = (double) s / steps;
                int x = (int) Math.floor(path.x(i - 1) + (path.x(i) - path.x(i - 1)) * t) - origin.getX();
                int z = (int) Math.floor(path.z(i - 1) + (path.z(i) - path.z(i - 1)) * t) - origin.getZ();
                if (x >= x0 && x <= x1) {
                    crossed = true;
                    if (!row.test(z)) {
                        return false;
                    }
                }
            }
        }
        return crossed;
    }

    private static String describe(@Nullable NavPath path) {
        if (path == null) {
            return "none";
        }
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < path.size(); i++) {
            s.append(i == 0 ? "" : " → ")
                    .append(String.format(Locale.ROOT, "(%.1f, %.1f, %.1f)", path.x(i), path.y(i), path.z(i)));
        }
        return s.toString();
    }

    /**
     * ⭐ <b>A nav modifier on a body</b>: with no box of its own, its failsafe box — here a wall of Null across the field
     * but for its first row, z 2. Gone round by that row; moved with the body, the ground it left plain again and the
     * ground it came to Null; made an obstacle, then made to replace only water, of which there is none; and gone with
     * the body.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void aNavModifierOnABodyIsGoneRoundAndGoesWithIt(GameTestHelper helper) {
        field(helper);
        NavigationSystem system = built(helper, 880);
        StudioEntity marker = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(13, 2, 16));
        MoverPrefabs.giveBody(marker, () -> {
            ESObject root = new ESObject("Modifier");
            NavModifierComponent template = new NavModifierComponent();
            // 13.5 ± 1 across, 16.5 ± 13 along: columns 12..14, rows 3..29
            template.setFailsafeExtent(1, 1, 13);
            root.addComponent(template);
            return root;
        });
        // ⚠️ the body's own copy of the prefab's, not the one built above
        NavModifierComponent modifier = ESEntityRuntime.find(marker, NavModifierComponent.class);
        helper.startSequence()
                .thenWaitUntil(() -> assertArea(helper, system, 13, 16, NavAreas.NULL, "under the body"))
                .thenExecute(() -> {
                    assertArea(helper, system, 13, 2, NavAreas.DEFAULT, "its first row left open");
                    NavPathfinder.Result round = across(helper, system, null);
                    helper.assertTrue(round.status() == NavPathfinder.Status.SUCCESS, "across: " + round.status());
                    helper.assertTrue(
                            crossesOnly(helper, round.path(), 12, 14, z -> z == 2),
                            "over the wall only by the open row: " + describe(round.path()));
                    marker.teleportTo(helper.absoluteVec(new Vec3(20.5, 2, 16.5)).x, marker.getY(), marker.getZ());
                })
                .thenWaitUntil(() -> assertArea(helper, system, 20, 16, NavAreas.NULL, "where it went"))
                .thenExecute(() -> {
                    assertArea(helper, system, 13, 16, NavAreas.DEFAULT, "where it was");
                    NavPathfinder.Result round = across(helper, system, null);
                    helper.assertTrue(
                            crossesOnly(helper, round.path(), 19, 21, z -> z == 2),
                            "round it where it is now: " + describe(round.path()));
                    modifier.setAreaClass(NavAreaName.of(NavAreas.OBSTACLE));
                })
                .thenWaitUntil(() -> assertArea(helper, system, 20, 16, NavAreas.OBSTACLE, "made an obstacle"))
                .thenExecute(() -> {
                    NavPathfinder.Result round = across(helper, system, null);
                    helper.assertTrue(
                            crossesOnly(helper, round.path(), 19, 21, z -> z == 2),
                            "gone round while there is a way round: " + describe(round.path()));
                    modifier.setAreaClassToReplace(NavAreaName.of(NavAreas.WATER));
                })
                .thenWaitUntil(() ->
                        assertArea(helper, system, 20, 16, NavAreas.DEFAULT, "replacing only water, there being none"))
                .thenExecute(() -> modifier.setAreaClassToReplace(NavAreaName.NONE))
                .thenWaitUntil(() ->
                        assertArea(helper, system, 20, 16, NavAreas.OBSTACLE, "replacing nothing: every cell again"))
                .thenExecute(() -> modifier.setAreaClass(NavAreaName.NONE))
                .thenWaitUntil(() -> assertArea(helper, system, 20, 16, NavAreas.DEFAULT, "no area, no change"))
                .thenExecute(() -> modifier.setAreaClass(NavAreaName.of(NavAreas.NULL)))
                .thenWaitUntil(() -> assertArea(helper, system, 20, 16, NavAreas.NULL, "Null again"))
                .thenExecute(marker::discard)
                .thenWaitUntil(() -> assertArea(helper, system, 20, 16, NavAreas.DEFAULT, "gone with the body"))
                .thenExecute(() -> {
                    NavPathfinder.Result straight = across(helper, system, null);
                    helper.assertTrue(
                            crossesOnly(helper, straight.path(), 19, 21, z -> z == 16),
                            "straight across now: " + describe(straight.path()));
                })
                .thenSucceed();
    }

    /**
     * <b>A modifier from Java and the filters over it</b>: an obstacle across the field is gone round by its open row,
     * walked straight through by a filter that makes it cheap, and never by one that excludes it — the row closed too,
     * as near as it gets. Where a replacing box meets it, the replacing one's area; where a cheaper area is given over
     * it, still the obstacle. Taken away, plain ground again.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aModifierFromJavaAndTheFiltersOverIt(GameTestHelper helper) {
        field(helper);
        NavigationSystem system = built(helper, 580);
        BlockPos o = helper.absolutePos(BlockPos.ZERO);
        Object wall = new Object();
        Object row = new Object();
        Object hole = new Object();
        Object puddle = new Object();
        system.setModifier(
                wall,
                new NavModifier(
                        o.getX() + 14,
                        o.getY() + 1,
                        o.getZ() + 3,
                        o.getX() + 17,
                        o.getY() + 4,
                        o.getZ() + 30,
                        NavAreas.OBSTACLE,
                        null,
                        false));
        NavQueryFilter cheap = NavQueryFilter.defaults().toBuilder()
                .cost(NavAreas.OBSTACLE, 1f)
                .build();
        NavQueryFilter kept =
                NavQueryFilter.defaults().toBuilder().exclude(NavAreas.OBSTACLE).build();
        helper.startSequence()
                .thenWaitUntil(() -> assertArea(helper, system, 15, 16, NavAreas.OBSTACLE, "the wall"))
                .thenExecute(() -> {
                    NavPathfinder.Result round = across(helper, system, null);
                    helper.assertTrue(
                            crossesOnly(helper, round.path(), 14, 16, z -> z == 2),
                            "round by the open row: " + describe(round.path()));
                    NavPathfinder.Result through = across(helper, system, cheap);
                    helper.assertTrue(
                            crossesOnly(helper, through.path(), 14, 16, z -> z == 16),
                            "straight through with a filter that makes it cheap: " + describe(through.path()));
                    system.setModifier(
                            row,
                            new NavModifier(
                                    o.getX() + 14,
                                    o.getY() + 1,
                                    o.getZ() + 2,
                                    o.getX() + 17,
                                    o.getY() + 4,
                                    o.getZ() + 3,
                                    NavAreas.OBSTACLE,
                                    null,
                                    false));
                    system.setModifier(
                            hole,
                            new NavModifier(
                                    o.getX() + 14,
                                    o.getY() + 1,
                                    o.getZ() + 16,
                                    o.getX() + 15,
                                    o.getY() + 4,
                                    o.getZ() + 17,
                                    NavAreas.NULL,
                                    NavAreas.OBSTACLE,
                                    false));
                    system.setModifier(
                            puddle,
                            new NavModifier(
                                    o.getX() + 16,
                                    o.getY() + 1,
                                    o.getZ() + 16,
                                    o.getX() + 17,
                                    o.getY() + 4,
                                    o.getZ() + 17,
                                    NavAreas.WATER,
                                    null,
                                    false));
                })
                .thenWaitUntil(() -> assertArea(helper, system, 15, 2, NavAreas.OBSTACLE, "the row closed"))
                .thenExecute(() -> {
                    assertArea(helper, system, 14, 16, NavAreas.NULL, "the obstacle replaced where the box says");
                    assertArea(helper, system, 15, 16, NavAreas.OBSTACLE, "beside it, still the obstacle");
                    assertArea(helper, system, 16, 16, NavAreas.OBSTACLE, "a cheaper area given over it loses");
                    NavPathfinder.Result through = across(helper, system, null);
                    helper.assertTrue(
                            through.status() == NavPathfinder.Status.SUCCESS,
                            "with no way round, walked: " + through.status());
                    NavPathfinder.Result out = across(helper, system, kept);
                    helper.assertTrue(
                            out.status() == NavPathfinder.Status.PARTIAL,
                            "never, by a filter that excludes it: " + out.status());
                    system.removeModifier(wall);
                    system.removeModifier(row);
                    system.removeModifier(hole);
                    system.removeModifier(puddle);
                })
                .thenWaitUntil(() -> assertArea(helper, system, 15, 16, NavAreas.DEFAULT, "taken away"))
                .thenExecute(() -> {
                    assertArea(helper, system, 14, 16, NavAreas.DEFAULT, "every one of them");
                    helper.assertTrue(system.modifier(wall) == null, "nothing kept for the owner");
                })
                .thenSucceed();
    }

    /**
     * <b>A body that is a dynamic obstacle</b>, standing in the middle of a corridor three wide: the ground under it is
     * the obstacle area and a walk down the corridor goes by it; switched off, plain ground again.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aDynamicObstacleIsWalkedBy(GameTestHelper helper) {
        field(helper);
        for (int x = 4; x <= 28; x++) {
            for (int y = 2; y <= 4; y++) {
                helper.setBlock(new BlockPos(x, y, 14), Blocks.STONE);
                helper.setBlock(new BlockPos(x, y, 18), Blocks.STONE);
            }
        }
        NavigationSystem system = built(helper, 580);
        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(15, 2, 16));
        MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject("Obstacle");
            root.addComponent(new CharacterMovementComponent());
            BodyShapeComponent template = new BodyShapeComponent().standing(0.8f, 1.9f, 1.6f);
            template.setDynamicObstacle(true);
            root.addComponent(template);
            return root;
        });
        BodyShapeComponent shape = ESEntityRuntime.find(body, BodyShapeComponent.class);
        helper.startSequence()
                .thenWaitUntil(() -> assertArea(helper, system, 15, 16, NavAreas.OBSTACLE, "under the body"))
                .thenExecute(() -> {
                    assertArea(helper, system, 15, 15, NavAreas.DEFAULT, "beside it");
                    assertArea(helper, system, 14, 16, NavAreas.DEFAULT, "behind it");
                    NavPathfinder.Result by = across(helper, system, null);
                    helper.assertTrue(
                            by.status() == NavPathfinder.Status.SUCCESS
                                    && crossesOnly(helper, by.path(), 15, 15, z -> z != 16),
                            "down the corridor by it: " + describe(by.path()));
                    shape.setDynamicObstacle(false);
                })
                .thenWaitUntil(() -> assertArea(helper, system, 15, 16, NavAreas.DEFAULT, "switched off"))
                .thenExecute(body::discard)
                .thenSucceed();
    }

    /**
     * <b>Null closes the air too</b>: a tube of stone, a wall of Null across it but for a hole two blocks square — a
     * flight down the tube goes through the hole. Over the tube, in the sky, one straight flight; a box of Null put up
     * across it, that path stale, and the new one keeps out of the box.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aFlyerKeepsOutOfTheAirNullCloses(GameTestHelper helper) {
        field(helper);
        for (int x = 2; x <= 29; x++) {
            for (int y = 4; y <= 14; y++) {
                for (int z = 6; z <= 16; z++) {
                    if (y == 4 || y == 14 || z == 6 || z == 16 || x == 2 || x == 29) {
                        helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                    }
                }
            }
        }
        NavigationSystem system = built(helper, 580);
        BlockPos o = helper.absolutePos(BlockPos.ZERO);
        // inside: x 3..28, y 5..13, z 7..15; the hole at y 9..10, z 10..11
        double x0 = o.getX() + 15;
        double x1 = o.getX() + 17;
        system.setModifier(
                "below",
                new NavModifier(
                        x0, o.getY() + 5, o.getZ() + 7, x1, o.getY() + 9, o.getZ() + 16, NavAreas.NULL, null, false));
        system.setModifier(
                "above",
                new NavModifier(
                        x0, o.getY() + 11, o.getZ() + 7, x1, o.getY() + 14, o.getZ() + 16, NavAreas.NULL, null, false));
        system.setModifier(
                "left",
                new NavModifier(
                        x0, o.getY() + 9, o.getZ() + 7, x1, o.getY() + 11, o.getZ() + 10, NavAreas.NULL, null, false));
        system.setModifier(
                "right",
                new NavModifier(
                        x0, o.getY() + 9, o.getZ() + 12, x1, o.getY() + 11, o.getZ() + 16, NavAreas.NULL, null, false));
        Vec3 inFrom = at(helper, 5.5, 7, 11.5);
        Vec3 inTo = at(helper, 26.5, 7, 11.5);
        Vec3 skyFrom = at(helper, 5.5, 18, 11.5);
        Vec3 skyTo = at(helper, 26.5, 18, 11.5);
        NavPath[] straight = new NavPath[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(system.isSettled(), "still building"))
                .thenExecute(() -> {
                    NavPathfinder.Result tube = system.findPathSync(
                            NavPathQuery.of(FLYER, inFrom.x, inFrom.y, inFrom.z, inTo.x, inTo.y, inTo.z));
                    helper.assertTrue(tube.status() == NavPathfinder.Status.SUCCESS, "down the tube: " + tube.status());
                    helper.assertTrue(
                            throughOnly(tube.path(), x0, x1, o.getY() + 9, o.getY() + 11, o.getZ() + 10, o.getZ() + 12),
                            "through the wall only by its hole: " + describe(tube.path()));
                    NavPathfinder.Result sky = system.findPathSync(
                            NavPathQuery.of(FLYER, skyFrom.x, skyFrom.y, skyFrom.z, skyTo.x, skyTo.y, skyTo.z));
                    helper.assertTrue(
                            sky.status() == NavPathfinder.Status.SUCCESS
                                    && sky.path().size() == 2,
                            "over the tube, one straight flight: " + describe(sky.path()));
                    straight[0] = sky.path();
                    system.setModifier(
                            "sky",
                            new NavModifier(
                                    x0,
                                    o.getY() + 16,
                                    o.getZ() + 2,
                                    x1,
                                    o.getY() + 21,
                                    o.getZ() + 30,
                                    NavAreas.NULL,
                                    null,
                                    false));
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        system.isSettled() && !system.isUpToDate(straight[0]),
                        "a box of Null across it: that flight goes stale"))
                .thenExecute(() -> {
                    NavPathfinder.Result sky = system.findPathSync(
                            NavPathQuery.of(FLYER, skyFrom.x, skyFrom.y, skyFrom.z, skyTo.x, skyTo.y, skyTo.z));
                    helper.assertTrue(sky.status() == NavPathfinder.Status.SUCCESS, "still there: " + sky.status());
                    helper.assertTrue(
                            keepsOut(
                                    sky.path(),
                                    x0,
                                    x1,
                                    o.getY() + 16,
                                    o.getY() + 21,
                                    o.getZ() + 2,
                                    o.getZ() + 30,
                                    FLYER),
                            "and out of the box: " + describe(sky.path()));
                    for (String owner : new String[] {"below", "above", "left", "right", "sky"}) {
                        system.removeModifier(owner);
                    }
                })
                .thenSucceed();
    }

    /** Whether every place along {@code path} with x in [x0, x1) has y in [y0, y1) and z in [z0, z1), and one does. */
    private static boolean throughOnly(
            @Nullable NavPath path, double x0, double x1, double y0, double y1, double z0, double z1) {
        if (path == null) {
            return false;
        }
        boolean crossed = false;
        for (int i = 1; i < path.size(); i++) {
            for (int s = 0; s <= 200; s++) {
                double t = s / 200.0;
                double x = path.x(i - 1) + (path.x(i) - path.x(i - 1)) * t;
                double y = path.y(i - 1) + (path.y(i) - path.y(i - 1)) * t;
                double z = path.z(i - 1) + (path.z(i) - path.z(i - 1)) * t;
                if (x >= x0 && x < x1) {
                    crossed = true;
                    if (y < y0 || y >= y1 || z < z0 || z >= z1) {
                        return false;
                    }
                }
            }
        }
        return crossed;
    }

    /** Whether a body of {@code agent}'s size flown along {@code path} is never inside the box. */
    private static boolean keepsOut(
            @Nullable NavPath path, double x0, double x1, double y0, double y1, double z0, double z1, NavAgent agent) {
        if (path == null) {
            return false;
        }
        double half = agent.width16() / 32.0;
        double height = agent.height16() / 16.0;
        for (int i = 1; i < path.size(); i++) {
            for (int s = 0; s <= 200; s++) {
                double t = s / 200.0;
                double x = path.x(i - 1) + (path.x(i) - path.x(i - 1)) * t;
                double y = path.y(i - 1) + (path.y(i) - path.y(i - 1)) * t;
                double z = path.z(i - 1) + (path.z(i) - path.z(i - 1)) * t;
                if (x + half > x0 && x - half < x1 && y + height > y0 && y < y1 && z + half > z0 && z - half < z1) {
                    return false;
                }
            }
        }
        return true;
    }

    /** <b>A nav modifier saved and read back</b>: its areas by id, one nothing registered kept as it was. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aNavModifierIsSavedByAreaIds(GameTestHelper helper) {
        NavModifierComponent modifier = new NavModifierComponent();
        helper.assertTrue(
                NavAreas.NULL.id().equals(modifier.areaClass().id())
                        && modifier.areaClassToReplace().isBlank()
                        && modifier.includeAgentHeight(),
                "Unreal's defaults: Null, replacing nothing, the body's height" + " included");
        modifier.setAreaClass(NavAreaName.of(NavAreas.OBSTACLE));
        modifier.setAreaClassToReplace(NavAreaName.of("othermod:mud"));
        modifier.setFailsafeExtent(2, 3, 4);
        CompoundTag saved = modifier.serialize();
        NavModifierComponent loaded = new NavModifierComponent();
        loaded.deserialize(saved);
        helper.assertTrue(NavAreas.OBSTACLE.id().equals(loaded.areaClass().id()), "its area: " + loaded.areaClass());
        helper.assertTrue(
                "othermod:mud".equals(loaded.areaClassToReplace().id()),
                "an area nothing registered kept: " + loaded.areaClassToReplace());
        helper.assertTrue(
                loaded.failsafeExtent().x == 2 && loaded.failsafeExtent().y == 3 && loaded.failsafeExtent().z == 4,
                "its failsafe box: " + loaded.failsafeExtent());
        helper.assertTrue(loaded.modifier() == null, "on no body, nothing laid");
        helper.succeed();
    }
}
