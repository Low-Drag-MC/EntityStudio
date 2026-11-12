package com.lowdragmc.entitystudio.core.navigation;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>Boxes that change the ground's area</b> (doc 60 §3.1): what a box covers, Unreal's order where several meet, what
 * the builder makes of them, what the search and the flying search do with it.
 */
class NavModifierTest {

    private static final long STONE = NavTestWorld.STONE;
    /** Shut to everyone, as Null is, but cheap — what a dearer box laid over it opens again. */
    private static final NavArea SHUT = NavAreas.register(
            NavArea.builder("entitystudio_test:modifier_shut").cost(2f).flags(0).priority(60));

    private static final int FLIES = NavCapabilities.bits(NavCapabilities.FLY);
    private static final NavAgent FLYER =
            NavAgent.of(0.6f, 0.6f, 0.5f, 0f, 3f, 4f, 2f, 2f, 2f, FLIES).withFlySpeed(6f);

    private static NavModifier box(double x0, double y0, double z0, double x1, double y1, double z1, NavArea area) {
        return new NavModifier(x0, y0, z0, x1, y1, z1, area, null, false);
    }

    private static NavModifier replacing(
            double x0, double y0, double z0, double x1, double y1, double z1, NavArea area, NavArea replace) {
        return new NavModifier(x0, y0, z0, x1, y1, z1, area, replace, false);
    }

    /** The area of the cell whose feet are in block ({@code x}, {@code y}, {@code z}); −1 for no cell. */
    private static int areaAt(NavTestWorld world, int x, int y, int z) {
        NavSection section = world.section(x >> 4, y >> 4, z >> 4);
        int found = section.find(x & 15, y & 15, z & 15);
        return found < 0 ? -1 : NavCell.area(section.cell(found));
    }

    private static NavPathfinder.Result walk(NavTestWorld world, double sx, double sz, double gx, double gz) {
        return new NavPathfinder().find(world, NavPathQuery.of(NavAgent.HUMANOID, sx, 1, sz, gx, 1, gz));
    }

    @Test
    void aBoxCoversTheColumnsItOverlapsAndTheFloorsInIt() {
        NavModifier modifier = box(10, 1, 5, 11, 3, 7.2, NavAreas.NULL);
        assertTrue(modifier.coversFloor(10, 16, 5));
        assertFalse(modifier.coversFloor(11, 16, 5), "a box ending on a block's edge does not reach into it");
        assertFalse(modifier.coversFloor(9, 16, 5));
        assertTrue(modifier.coversFloor(10, 16, 7), "one reaching a little way in does");
        assertFalse(modifier.coversFloor(10, 16, 8));
        assertTrue(modifier.coversFloor(10, 15, 5), "a sixteenth under its bottom: Unreal's one cell height");
        assertFalse(modifier.coversFloor(10, 14, 5));
        assertTrue(modifier.coversFloor(10, 48, 5), "its top");
        assertFalse(modifier.coversFloor(10, 49, 5));
        NavModifier hanging = new NavModifier(10, 4, 5, 11, 5, 6, NavAreas.NULL, null, true);
        assertTrue(
                hanging.coversFloor(10, 64 - NavAgent.HUMANOID.height16() - 1, 5),
                "including a body's height: the ground under something hanging overhead");
        assertFalse(hanging.coversFloor(10, 64 - NavAgent.HUMANOID.height16() - 2, 5));
        assertTrue(modifier.coversBlock(10, 1, 5) && modifier.coversBlock(10, 2, 7));
        assertTrue(modifier.touches(0, 0, 0) && !modifier.touches(1, 0, 0) && !modifier.touches(0, 1, 0));
        assertFalse(modifier.coversBlock(10, 3, 5), "a block it only touches the bottom of");
        assertFalse(modifier.coversBlock(10, 0, 5));
        assertThrows(
                IllegalArgumentException.class,
                () -> box(0, 0, 0, 1, 1, 1, NavAreas.JUMP),
                "a cell's area is ground, never a move");
    }

    @Test
    void theDearestIsLaidLastAndReplacingComesAfterGiving() {
        NavModifier obstacle = box(0, 0, 0, 4, 4, 4, NavAreas.OBSTACLE);
        NavModifier nobody = box(0, 0, 0, 4, 4, 4, NavAreas.NULL);
        NavModifier water = box(0, 0, 0, 4, 4, 4, NavAreas.WATER);
        NavModifier back = replacing(0, 0, 0, 4, 4, 4, NavAreas.DANGER_FIRE, NavAreas.NULL);
        NavModifier[] sorted = NavModifier.sorted(List.of(back, nobody, water, obstacle));
        assertArrayEquals(
                new NavModifier[] {water, obstacle, nobody, back},
                sorted,
                "giving before replacing; cheapest first, so the dearest is laid last");
        assertEquals(
                NavAreas.DANGER_FIRE.index(),
                NavModifier.apply(sorted, NavAreas.DEFAULT.index(), 1, 16, 1),
                "laid in order: nobody's ground, then that replaced");
        assertEquals(
                NavAreas.NULL.index(),
                NavModifier.apply(
                        NavModifier.sorted(List.of(nobody, obstacle, water)), NavAreas.DEFAULT.index(), 1, 16, 1),
                "however they were added");
        assertEquals(
                NavAreas.DEFAULT.index(),
                NavModifier.apply(sorted, NavAreas.DEFAULT.index(), 5, 16, 1),
                "outside every box the blocks' own");
    }

    @Test
    void replacingChangesOnlyItsOwnArea() {
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(5, 1, 0, 5, 1, 0, NavTestWorld.WATER)
                .modify(replacing(0, 0, 0, 10, 4, 4, NavAreas.OBSTACLE, NavAreas.DEFAULT));
        assertEquals(NavAreas.OBSTACLE.index(), areaAt(world, 2, 1, 2), "plain ground in it");
        assertEquals(NavAreas.WATER.index(), areaAt(world, 5, 1, 0), "the water in it left as it is");
        assertEquals(NavAreas.WATER_BORDER.index(), areaAt(world, 6, 1, 0), "and the ground beside water");
        assertEquals(NavAreas.DEFAULT.index(), areaAt(world, 12, 1, 2), "outside it");
    }

    @Test
    void whatTheBlocksMadeAPlaceIsSortedWithTheBoxes() {
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(3, 1, 3, 3, 1, 3, NavTestWorld.LAVA)
                .modify(box(2, 1, 2, 6, 3, 6, NavAreas.OBSTACLE));
        assertEquals(NavAreas.LAVA.index(), areaAt(world, 3, 1, 3), "an obstacle on lava: lava is dearer");
        assertEquals(NavAreas.OBSTACLE.index(), areaAt(world, 4, 1, 3), "beside it, the obstacle is dearer");
        assertEquals(NavAreas.OBSTACLE.index(), areaAt(world, 5, 1, 5), "and plain ground is any box's");
        assertEquals(NavAreas.DEFAULT.index(), areaAt(world, 6, 1, 3), "the box ends where it ends");

        NavTestWorld wet = new NavTestWorld()
                .ground()
                .fill(3, 1, 3, 3, 1, 3, NavTestWorld.WATER)
                .fill(8, 1, 3, 8, 1, 3, NavTestWorld.LAVA)
                .modify(box(2, 1, 2, 5, 3, 5, NavAreas.DEFAULT))
                .modify(box(8, 1, 3, 9, 3, 4, NavAreas.NULL))
                .modify(replacing(3, 1, 3, 4, 3, 4, NavAreas.DEFAULT, NavAreas.WATER));
        assertEquals(NavAreas.DEFAULT.index(), areaAt(wet, 3, 1, 3), "replacing is what makes water something else");
        assertEquals(
                NavAreas.WATER_BORDER.index(),
                areaAt(wet, 4, 1, 3),
                "plain ground given over the water's border leaves it: the border is dearer");
        assertEquals(NavAreas.NULL.index(), areaAt(wet, 8, 1, 3), "Null on lava: Null is laid last");
    }

    @Test
    void nobodyWalksNullGroundAndAnObstacleIsGoneRoundWhileThereIsAWayRound() {
        // a strip across the field at x 10..11, the whole width of the world, but for a gap at z 30
        NavTestWorld world = new NavTestWorld()
                .ground()
                .modify(box(10, 0, -8, 12, 3, 30, NavAreas.NULL))
                .modify(box(10, 0, 31, 12, 3, 41, NavAreas.NULL));
        NavPathfinder.Result around = walk(world, 4.5, 4.5, 16.5, 4.5);
        assertEquals(NavPathfinder.Status.SUCCESS, around.status());
        assertTrue(crossesOnlyAt(around.path(), 30), "across the strip only through the gap");

        NavTestWorld closed = new NavTestWorld().ground().modify(box(10, 0, -8, 12, 3, 41, NavAreas.NULL));
        assertSame(
                NavPathfinder.Status.PARTIAL,
                walk(closed, 4.5, 4.5, 16.5, 4.5).status(),
                "with no gap, nobody gets over");
        NavQueryFilter free =
                NavQueryFilter.defaults().toBuilder().cost(NavAreas.NULL, 1f).build();
        assertSame(
                NavPathfinder.Status.PARTIAL,
                new NavPathfinder()
                        .find(
                                closed,
                                NavPathQuery.of(NavAgent.HUMANOID, 4.5, 1, 4.5, 16.5, 1, 4.5)
                                        .withFilter(free))
                        .status(),
                "whatever a filter says");

        NavTestWorld obstacle = new NavTestWorld().ground().modify(box(10, 0, -8, 12, 3, 41, NavAreas.OBSTACLE));
        NavPathfinder.Result through = walk(obstacle, 4.5, 4.5, 16.5, 4.5);
        assertEquals(NavPathfinder.Status.SUCCESS, through.status(), "an obstacle with no way round is walked");
        NavTestWorld gapped = new NavTestWorld()
                .ground()
                .modify(box(10, 0, -8, 12, 3, 30, NavAreas.OBSTACLE))
                .modify(box(10, 0, 31, 12, 3, 41, NavAreas.OBSTACLE));
        assertTrue(
                crossesOnlyAt(walk(gapped, 4.5, 4.5, 16.5, 4.5).path(), 30), "with one, it is gone round, however far");
    }

    /**
     * Whether every place along {@code path}, a tenth of a block apart, over columns x 10..11 is over row {@code z} —
     * and one is.
     */
    private static boolean crossesOnlyAt(NavPath path, int z) {
        assertNotNull(path);
        boolean crossed = false;
        for (int i = 1; i < path.size(); i++) {
            for (int s = 0; s <= 100; s++) {
                double t = s / 100.0;
                double x = path.x(i - 1) + (path.x(i) - path.x(i - 1)) * t;
                double at = path.z(i - 1) + (path.z(i) - path.z(i - 1)) * t;
                if (x >= 10 && x < 12) {
                    crossed = true;
                    if (Math.floor(at) != z) {
                        return false;
                    }
                }
            }
        }
        return crossed;
    }

    @Test
    void aBigBodyHalfOnNullGroundIsOnIt() {
        NavAgent big = NavAgent.HUMANOID.withSize(1.9f, 1.9f);
        // a strip one block wide but for a gap one block wide at z 20
        NavTestWorld world = new NavTestWorld()
                .ground()
                .modify(box(10, 0, -8, 11, 3, 20, NavAreas.NULL))
                .modify(box(10, 0, 21, 11, 3, 41, NavAreas.NULL));
        assertSame(
                NavPathfinder.Status.SUCCESS,
                new NavPathfinder()
                        .find(world, NavPathQuery.of(NavAgent.HUMANOID, 4.5, 1, 4.5, 16.5, 1, 4.5))
                        .status(),
                "a body one across goes through the gap");
        assertSame(
                NavPathfinder.Status.PARTIAL,
                new NavPathfinder()
                        .find(world, NavPathQuery.of(big, 4, 1, 4, 16, 1, 4))
                        .status(),
                "a body two across does not: one of its columns would be on Null");
    }

    @Test
    void nullClosesTheAirItFillsAndNothingElseDoes() {
        NavTestWorld world = new NavTestWorld()
                .ground()
                .modify(box(4, 20, 4, 6, 22, 6, NavAreas.NULL))
                .modify(box(20, 20, 4, 22, 22, 6, NavAreas.OBSTACLE))
                .modify(replacing(4, 20, 20, 6, 22, 22, NavAreas.NULL, NavAreas.DEFAULT))
                .modify(box(20, 20, 20, 22, 22, 22, SHUT))
                .modify(box(20, 20, 20, 21, 22, 22, NavAreas.OBSTACLE));
        NavVolume volume = world.section(0, 1, 0).volume();
        assertTrue(volume.blocked(4, 4, 4) && volume.blocked(5, 5, 5), "Null fills its box");
        assertFalse(volume.blocked(6, 4, 4) || volume.blocked(4, 6, 4), "and no more");
        assertSame(NavVolume.AIR, world.section(1, 1, 0).volume(), "an obstacle closes nothing");
        assertSame(NavVolume.AIR, world.section(0, 1, 1).volume(), "nor does replacing, where there is no area");
        NavVolume shut = world.section(1, 1, 1).volume();
        assertFalse(shut.blocked(4, 4, 4), "a dearer box over a shut one opens it again");
        assertTrue(shut.blocked(5, 4, 4), "beside it the shut one is the dearest");
        assertSame(
                NavVolume.SOLID,
                NavVolume.SOLID.closedBy(new NavModifier[] {box(0, 0, 0, 16, 16, 16, NavAreas.NULL)}, 0, 0, 0));
    }

    @Test
    void aFlyerGoesRoundANullBoxInTheAir() {
        // a wall of Null across the whole known world at x 9..11 — under the ground is air too — but for a hole at y
        // 10..12, z 8..10
        NavTestWorld world = new NavTestWorld()
                .ground()
                .modify(box(9, -32, -32, 12, 10, 64, NavAreas.NULL))
                .modify(box(9, 13, -32, 12, 64, 64, NavAreas.NULL))
                .modify(box(9, 10, -32, 12, 13, 8, NavAreas.NULL))
                .modify(box(9, 10, 11, 12, 13, 64, NavAreas.NULL));
        NavPathfinder.Result result =
                new NavVolumeSearch().find(world, NavPathQuery.of(FLYER, 4.5, 10, 4.5, 20.5, 10, 4.5));
        assertEquals(NavPathfinder.Status.SUCCESS, result.status());
        NavPath path = result.path();
        boolean crossed = false;
        for (int i = 1; i < path.size(); i++) {
            for (int s = 0; s <= 100; s++) {
                double t = s / 100.0;
                double x = path.x(i - 1) + (path.x(i) - path.x(i - 1)) * t;
                double y = path.y(i - 1) + (path.y(i) - path.y(i - 1)) * t;
                double z = path.z(i - 1) + (path.z(i) - path.z(i - 1)) * t;
                if (x >= 9 && x < 12) {
                    crossed = true;
                    assertTrue(
                            y >= 10 && y < 13 && z >= 8 && z < 11,
                            "through the wall only where it is open: " + x + " " + y + " " + z);
                }
            }
        }
        assertTrue(crossed);
    }
}
