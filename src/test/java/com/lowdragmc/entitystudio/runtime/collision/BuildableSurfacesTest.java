package com.lowdragmc.entitystudio.runtime.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

/** The geometry and the record behind buildable colliders (doc 83), without a level. */
class BuildableSurfacesTest {

    private static BlockPos behind(double x, double y, double z, Direction face) {
        return BuildableSurfaces.cellBehind(new Vector3d(x, y, z), face);
    }

    @Test
    void aFaceIsTheCellOnTheFarSideOfTheNearestGridLine() {
        assertEquals(new BlockPos(3, 3, 3), behind(3.5, 4.0, 3.5, Direction.UP), "a top on the grid");
        assertEquals(new BlockPos(3, 3, 3), behind(3.5, 4.3, 3.5, Direction.UP), "sunk under it");
        assertEquals(new BlockPos(3, 4, 3), behind(3.5, 4.6, 3.5, Direction.UP), "standing off the one below");
        assertEquals(new BlockPos(3, 3, 3), behind(3.5, 3.0, 3.5, Direction.DOWN), "an underside: the cell above");
        assertEquals(new BlockPos(4, 3, 3), behind(5.0, 3.5, 3.5, Direction.EAST), "an east face: the cell west");
        assertEquals(new BlockPos(2, 3, 3), behind(2.0, 3.5, 3.5, Direction.WEST), "a west face: the cell east");
        assertEquals(new BlockPos(-4, -1, 2), behind(-3.7, -0.4, 2.9, Direction.UP), "below zero, floored across");
        assertEquals(new BlockPos(1, 2, -6), behind(1.2, 2.5, -5.6, Direction.NORTH), "a north face");
    }

    private static BlockPos metIn(double x, double y, double z, Direction face) {
        return BuildableSurfaces.cellMetIn(new Vec3(x, y, z), face, behind(x, y, z, face));
    }

    @Test
    void theOutlinedCellIsTheOneTheSurfaceIsIn() {
        assertEquals(new BlockPos(3, 4, 3), metIn(3.5, 4.6, 3.5, Direction.UP), "a top in its cell's upper half");
        assertEquals(new BlockPos(3, 4, 3), metIn(3.5, 4.3, 3.5, Direction.UP), "lower: the cell a block goes into");
        assertEquals(new BlockPos(3, 3, 3), metIn(3.5, 4.0, 3.5, Direction.UP), "a top on the grid: the cell under");
        assertEquals(new BlockPos(3, 3, 3), metIn(3.5, 4.0004, 3.5, Direction.UP), "a hair over the grid, rounded");
        assertEquals(new BlockPos(3, 3, 3), metIn(3.5, 3.0, 3.5, Direction.DOWN), "an underside on the grid");
        assertEquals(new BlockPos(3, 2, 3), metIn(3.5, 2.7, 3.5, Direction.DOWN), "an underside high in its cell");
        assertEquals(
                new BlockPos(2, 3, 3), metIn(2.2, 3.5, 3.5, Direction.WEST), "a west face in its cell's west half");
        assertEquals(
                new BlockPos(5, 3, 3), metIn(5.3, 3.5, 3.5, Direction.EAST), "an east face in its cell's west half");
        assertEquals(new BlockPos(-4, -1, 2), metIn(-3.7, -0.4, 2.9, Direction.UP), "below zero, floored across");
        assertEquals(new BlockPos(3, 3, 5), metIn(3.5, 3.5, 5.7, Direction.NORTH), "a north face in its south half");
        assertEquals(new BlockPos(3, 3, 5), metIn(3.5, 3.5, 5.3, Direction.SOUTH), "a south face in its north half");
        assertEquals(new BlockPos(3, 3, 5), metIn(3.5, 3.5, 5.0, Direction.NORTH), "a north face on the grid");
        assertEquals(new BlockPos(3, 3, 4), metIn(3.5, 3.5, 5.0, Direction.SOUTH), "a south face on the grid");
        double[] nearLines = {0, 0.0005, -0.0005, 0.0015, -0.0015, 0.3, 0.7};
        for (Direction face : Direction.values()) {
            for (int line = -2; line <= 2; line++) {
                for (double off : nearLines) {
                    double along = line + off;
                    double x = face.getAxis() == Direction.Axis.X ? along : 0.5;
                    double y = face.getAxis() == Direction.Axis.Y ? along : 0.5;
                    double z = face.getAxis() == Direction.Axis.Z ? along : 0.5;
                    BlockPos behind = behind(x, y, z, face);
                    BlockPos in = metIn(x, y, z, face);
                    boolean onLine = Math.abs(off) <= 1.0E-3;
                    int expected = onLine
                            ? (face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? line - 1 : line)
                            : (int) Math.floor(along);
                    assertEquals(expected, face.getAxis().choose(in.getX(), in.getY(), in.getZ()), face + " " + along);
                    assertTrue(in.equals(behind) || in.equals(behind.relative(face)), face + " " + along);
                    assertEquals(
                            onLine ? -off : 0,
                            BuildableSurfaces.toLine(new Vec3(x, y, z), face),
                            1e-12,
                            "moved onto the line it is taken to be on: " + face + " " + along);
                }
            }
        }
    }

    @Test
    void theSupportTypesAskVanillasPartsOfAFace() {
        assertEquals(1, BuildableSurfaces.samples(SupportType.CENTER).length);
        assertEquals(8, BuildableSurfaces.samples(SupportType.RIGID).length);
        assertEquals(9, BuildableSurfaces.samples(SupportType.FULL).length);
        for (float[] point : BuildableSurfaces.samples(SupportType.RIGID)) {
            assertFalse(point[0] == 0f && point[1] == 0f, "the rim has no middle");
            // vanilla's rim is the outer two sixteenths: a point in it is within it on one axis at least
            float out = Math.max(Math.abs(point[0]), Math.abs(point[1]));
            assertTrue(out > 6f / 16f && out < 0.5f, "on the rim: " + out);
        }
    }

    private static final long CELL = BlockPos.asLong(3, 3, 3);

    @Test
    void aFaceHeldWholeIsHeldByItsMiddleAndItsRimButNotTheOtherWay() {
        SurfaceSupports supports = new SurfaceSupports();
        UUID owner = UUID.randomUUID();
        supports.hold(CELL, owner, Direction.UP, SupportType.CENTER);
        assertTrue(supports.holds(CELL, Direction.UP, SupportType.CENTER, 0));
        assertFalse(supports.holds(CELL, Direction.UP, SupportType.RIGID, 0), "its rim was never asked");
        assertFalse(supports.holds(CELL, Direction.UP, SupportType.FULL, 0));
        assertFalse(supports.holds(CELL, Direction.EAST, SupportType.CENTER, 0), "another face");
        supports.hold(CELL, owner, Direction.UP, SupportType.FULL);
        assertTrue(supports.holds(CELL, Direction.UP, SupportType.RIGID, 0));
        assertTrue(supports.holds(CELL, Direction.UP, SupportType.FULL, 0));
    }

    @Test
    void aChangedSurfaceHoldsForTheGraceAndAnotherOnesIsLeftAlone() {
        SurfaceSupports supports = new SurfaceSupports();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        long other = BlockPos.asLong(9, 3, 3);
        supports.hold(CELL, first, Direction.UP, SupportType.FULL);
        supports.hold(other, second, Direction.UP, SupportType.FULL);
        supports.changed(first, 100);
        assertEquals(1, supports.staleCount());
        assertTrue(supports.holds(CELL, Direction.UP, SupportType.FULL, 100 + SurfaceSupports.GRACE - 1));
        assertFalse(supports.holds(CELL, Direction.UP, SupportType.FULL, 100 + SurfaceSupports.GRACE));
        assertTrue(supports.holds(other, Direction.UP, SupportType.FULL, 1000), "the other surface did not change");
    }

    /**
     * A face of a waiting cell asked again and still held does not take the cell out of the wait: a wall torch on its
     * side whose wall went must still be told, though the floor under the torch on its top is still there.
     */
    @Test
    void aWaitingCellHeldAgainStillWaitsForItsOtherFaces() {
        SurfaceSupports supports = new SurfaceSupports();
        UUID owner = UUID.randomUUID();
        supports.hold(CELL, owner, Direction.UP, SupportType.CENTER);
        supports.hold(CELL, owner, Direction.EAST, SupportType.FULL);
        supports.changed(owner, 100);
        supports.hold(CELL, owner, Direction.UP, SupportType.CENTER);
        assertEquals(1, supports.staleCount(), "still to be looked at again");
        assertTrue(supports.holds(CELL, Direction.UP, SupportType.CENTER, 100 + SurfaceSupports.GRACE - 1));
        assertFalse(supports.holds(CELL, Direction.EAST, SupportType.FULL, 100 + SurfaceSupports.GRACE));
    }

    @Test
    void oneSurfaceChangingTakesOnlyWhatWasInItsReach() {
        SurfaceSupports supports = new SurfaceSupports();
        UUID owner = UUID.randomUUID();
        long far = BlockPos.asLong(200, 3, 3);
        supports.hold(CELL, owner, Direction.UP, SupportType.FULL);
        supports.hold(far, owner, Direction.UP, SupportType.FULL);
        // the sections round the cell at (3, 3, 3): section 0 on every axis
        supports.changed(owner, 100, -1, -1, -1, 1, 1, 1);
        assertEquals(1, supports.staleCount());
        assertFalse(supports.holds(CELL, Direction.UP, SupportType.FULL, 100 + SurfaceSupports.GRACE));
        assertTrue(supports.holds(far, Direction.UP, SupportType.FULL, 1000), "the same owner's, out of its reach");
    }

    @Test
    void aCellTakenByAnotherSurfaceIsTheOthers() {
        SurfaceSupports supports = new SurfaceSupports();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        supports.hold(CELL, first, Direction.UP, SupportType.FULL);
        supports.hold(CELL, second, Direction.UP, SupportType.CENTER);
        supports.changed(first, 0);
        assertEquals(0, supports.staleCount(), "the first one no longer holds it");
        assertFalse(supports.holds(CELL, Direction.UP, SupportType.FULL, 0), "nor what only the first held");
        supports.changed(second, 0);
        assertEquals(1, supports.staleCount());
    }

    @Test
    void theRecordComesBackAsItWasSaved() {
        SurfaceSupports supports = new SurfaceSupports();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        long other = BlockPos.asLong(-7, 64, 12);
        supports.hold(CELL, first, Direction.UP, SupportType.FULL);
        supports.hold(other, second, Direction.EAST, SupportType.CENTER);
        supports.changed(second, 50);
        CompoundTag saved = supports.save(new CompoundTag(), null);
        SurfaceSupports read = SurfaceSupports.load(saved, null);
        assertEquals(2, read.size());
        assertEquals(1, read.staleCount());
        assertTrue(read.holds(CELL, Direction.UP, SupportType.FULL, 10_000));
        assertTrue(read.holds(other, Direction.EAST, SupportType.CENTER, 50 + SurfaceSupports.GRACE - 1));
        assertFalse(read.holds(other, Direction.EAST, SupportType.CENTER, 50 + SurfaceSupports.GRACE));
        assertFalse(
                read.holds(other, Direction.EAST, SupportType.CENTER, 10),
                "the clock went back: due, not held till 70");
        read.changed(first, 0);
        assertEquals(2, read.staleCount(), "owners came back with their cells");
    }
}
