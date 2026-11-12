package com.lowdragmc.entitystudio.core.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * <b>The section builder's rules</b> (doc 50 §4.14), against blocks written by hand.
 *
 * <p>Pure: the infos here are built the way {@code NavBlockTable} builds them, but by hand, so a red
 * test says "the builder reads this block wrong" and never "the table made an odd info". The table's
 * own classification of real block states is {@code NavBlockTableGameTest}'s.
 */
class NavSectionBuilderTest {

    // ---- blocks, as the table would describe them ----

    private static final long STONE =
            NavBlockInfo.of(NavBlockInfo.SOLID, 16, 0) | NavBlockInfo.COLLIDES | NavBlockInfo.FULL;
    private static final long BOTTOM_SLAB = NavBlockInfo.of(NavBlockInfo.SOLID, 8, 0) | NavBlockInfo.COLLIDES;
    private static final long TOP_SLAB = NavBlockInfo.of(NavBlockInfo.SOLID, 16, 8) | NavBlockInfo.COLLIDES;
    private static final long CARPET = NavBlockInfo.of(NavBlockInfo.SOLID, 1, 0) | NavBlockInfo.COLLIDES;
    private static final long FENCE = NavBlockInfo.of(NavBlockInfo.FENCE, 24, 0) | NavBlockInfo.COLLIDES;
    private static final long LADDER = NavBlockInfo.of(NavBlockInfo.CLIMBABLE, 16, 0) | NavBlockInfo.COLLIDES;
    private static final long CACTUS = NavBlockInfo.withDanger(
            NavBlockInfo.of(NavBlockInfo.DAMAGING, 15, 0) | NavBlockInfo.COLLIDES, NavBlockInfo.DANGER_OTHER);
    private static final long LAVA = NavBlockInfo.withDanger(
            NavBlockInfo.withFluid(NavBlockInfo.of(NavBlockInfo.BURNING, 0, 0), NavBlockInfo.FLUID_LAVA, 14),
            NavBlockInfo.DANGER_FIRE);
    private static final long WATER = NavBlockInfo.withDanger(
            NavBlockInfo.withFluid(NavBlockInfo.of(NavBlockInfo.PLANT, 0, 0), NavBlockInfo.FLUID_WATER, 14),
            NavBlockInfo.DANGER_WATER);
    private static final long POWDER_SNOW =
            NavBlockInfo.withSpeed(NavBlockInfo.of(NavBlockInfo.POWDER_SNOW, 0, 0), 0.9f);
    private static final long SOUL_SAND =
            NavBlockInfo.withSpeed(NavBlockInfo.of(NavBlockInfo.SOLID, 14, 0) | NavBlockInfo.COLLIDES, 0.4f);
    private static final long SHUT_OAK_DOOR = NavBlockInfo.withFacing(
            NavBlockInfo.of(NavBlockInfo.DOOR, 16, 0) | NavBlockInfo.COLLIDES | NavBlockInfo.BY_HAND, 3);
    private static final long OPEN_GATE = NavBlockInfo.withFacing(
            NavBlockInfo.of(NavBlockInfo.GATE, 0, 0) | NavBlockInfo.OPEN | NavBlockInfo.BY_HAND, 0);
    private static final long SHUT_GATE = NavBlockInfo.withFacing(
            NavBlockInfo.of(NavBlockInfo.GATE, 24, 0) | NavBlockInfo.COLLIDES | NavBlockInfo.BY_HAND, 0);
    /** Mangrove mud: a full block's footprint whose top stops at 14/16, like soul sand without the slowing. */
    private static final long MUD = NavBlockInfo.of(NavBlockInfo.SOLID, 14, 0) | NavBlockInfo.COLLIDES;

    private static final long COBWEB = NavBlockInfo.withSpeed(NavBlockInfo.of(NavBlockInfo.COBWEB, 0, 0), 0.25f);
    /** A big dripleaf's leaf: a floor floating in its block, 11/16 to 15/16. */
    private static final long DRIPLEAF = NavBlockInfo.of(NavBlockInfo.SOLID, 15, 11) | NavBlockInfo.COLLIDES;

    private static final long MAGMA = NavBlockInfo.withDanger(
            NavBlockInfo.of(NavBlockInfo.BURNING, 16, 0) | NavBlockInfo.COLLIDES | NavBlockInfo.FULL,
            NavBlockInfo.DANGER_FIRE);
    private static final long RAIL = NavBlockInfo.of(NavBlockInfo.RAIL, 0, 0);
    /** Minecraft's 2D data values: 0 south, 1 west, 2 north, 3 east. */
    private static final int NORTH = 2;

    private static final long LADDER_NORTH = NavBlockInfo.withFacing(LADDER | NavBlockInfo.LADDER, NORTH);
    private static final long OPEN_TRAPDOOR_NORTH = NavBlockInfo.withFacing(
            NavBlockInfo.of(NavBlockInfo.TRAPDOOR, 16, 0) | NavBlockInfo.COLLIDES | NavBlockInfo.OPEN, NORTH);

    /** A section of air with whatever is put in it; everything outside the window is unknown. */
    private static final class Blocks implements NavBlockSource {
        final Long2LongOpenHashMap at = new Long2LongOpenHashMap();
        boolean unknownWest;

        Blocks put(int x, int y, int z, long info) {
            at.put(pack(x, y, z), info);
            return this;
        }

        Blocks floor(int y, long info) {
            for (int x = -1; x <= 16; x++) {
                for (int z = -1; z <= 16; z++) {
                    put(x, y, z, info);
                }
            }
            return this;
        }

        @Override
        public long info(int x, int y, int z) {
            if (unknownWest && x < 0) {
                return NavBlockInfo.UNKNOWN;
            }
            return at.getOrDefault(pack(x, y, z), 0L);
        }

        private static long pack(int x, int y, int z) {
            return ((long) (x + 64) << 32) | ((long) (y + 64) << 16) | (z + 64);
        }
    }

    private static NavSection build(Blocks blocks) {
        return new NavSectionBuilder().build(0, 0, 0, 7, 3, NavEntryProfiles.flatOnly(), blocks);
    }

    private static long cell(NavSection section, int x, int y, int z) {
        int found = section.find(x, y, z);
        assertTrue(found >= 0, "expected a cell at " + x + " " + y + " " + z);
        return section.cell(found);
    }

    private static void noCell(NavSection section, int x, int y, int z) {
        assertEquals(-1, section.find(x, y, z), "expected no cell at " + x + " " + y + " " + z);
    }

    // ---- floors ----

    @Test
    void standingOnStoneIsTheBlockAboveItWithTheFloorAtItsBottom() {
        NavSection section = build(new Blocks().floor(0, STONE));
        long cell = cell(section, 5, 1, 5);
        assertEquals(0, NavCell.floor(cell));
        assertEquals(NavAreas.DEFAULT.index(), NavCell.area(cell));
        assertEquals(
                (1 + NavSectionBuilder.HEADROOM_REACH + 1) * 16 - 16,
                NavCell.headroom(cell),
                "nothing within reach: at least what was looked at — the reach, and the rest of the feet block");
        assertEquals(256, section.size(), "one cell per column, nothing else");
        assertEquals(7, section.version());
        assertEquals(3, section.generation());
    }

    @Test
    void aBottomSlabHoldsItsOwnCellAtHalfABlockAndNoneAboveIt() {
        NavSection section = build(new Blocks().floor(0, STONE).put(4, 1, 4, BOTTOM_SLAB));
        assertEquals(8, NavCell.floor(cell(section, 4, 1, 4)), "the slab's own block, floor 8/16");
        noCell(section, 4, 2, 4);
    }

    @Test
    void aCarpetAndAMossCarpetLiftTheFloorASixteenth() {
        NavSection section = build(new Blocks().floor(0, STONE).put(2, 1, 2, CARPET));
        assertEquals(1, NavCell.floor(cell(section, 2, 1, 2)));
    }

    @Test
    void standingOnAFenceIsHalfABlockIntoTheBlockAboveIt() {
        NavSection section = build(new Blocks().floor(0, STONE).put(3, 1, 3, FENCE));
        noCell(section, 3, 1, 3);
        assertEquals(8, NavCell.floor(cell(section, 3, 2, 3)), "24/16 above the fence's bottom");
    }

    @Test
    void soulSandIsAFloorInsideItsBlockAndSlowsWhatStandsOnIt() {
        NavSection section = build(new Blocks().floor(0, STONE).put(6, 1, 6, SOUL_SAND));
        long cell = cell(section, 6, 1, 6);
        assertEquals(14, NavCell.floor(cell));
        assertEquals(38, NavCell.slow(cell), "(1 - 0.4) * 64, rounded");
    }

    @Test
    void aCarpetOnAFenceIsStoodOnAtTheFencesHeight() {
        NavSection section =
                build(new Blocks().floor(0, STONE).put(3, 1, 3, FENCE).put(3, 2, 3, CARPET));
        assertEquals(8, NavCell.floor(cell(section, 3, 2, 3)), "the fence reaches 8/16 into the carpet's block");
    }

    @Test
    void aFloorFloatingInItsBlockIsStillAFloor() {
        NavSection section = build(new Blocks().floor(0, STONE).put(5, 1, 5, DRIPLEAF));
        assertEquals(15, NavCell.floor(cell(section, 5, 1, 5)), "on the leaf, though nothing is under it in its block");
        noCell(section, 5, 2, 5);
    }

    @Test
    void aFullBlockThatIsClimbableIsStoodOnNotClimbedThrough() {
        long climbableBlock = LADDER | NavBlockInfo.FULL;
        NavSection section = build(new Blocks().floor(0, STONE).put(4, 1, 4, climbableBlock));
        noCell(section, 4, 1, 4);
        assertEquals(0, NavCell.floor(cell(section, 4, 2, 4)));
    }

    @Test
    void aThinFloorOverSomethingSlowOrBurningIsSlowOrBurning() {
        NavSection section = build(new Blocks()
                .floor(0, STONE)
                .put(2, 1, 2, SOUL_SAND)
                .put(2, 2, 2, CARPET)
                .put(9, 1, 9, MAGMA)
                .put(9, 2, 9, CARPET));
        assertEquals(38, NavCell.slow(cell(section, 2, 2, 2)), "a carpet does not keep soul sand's pull off");
        assertEquals(NavAreas.DAMAGE_FIRE.index(), NavCell.area(cell(section, 9, 2, 9)), "nor magma's heat");
        NavSection slab = build(new Blocks().floor(0, MAGMA).put(9, 1, 9, BOTTOM_SLAB));
        assertEquals(
                NavAreas.DANGER_FIRE.index(),
                NavCell.area(cell(slab, 9, 1, 9)),
                "half a slab does: only the magma around it is near");
    }

    // ---- headroom ----

    @Test
    void headroomRunsToTheFirstThingAHeadHits() {
        NavSection section =
                build(new Blocks().floor(0, STONE).put(1, 3, 1, STONE).put(2, 3, 2, TOP_SLAB));
        assertEquals(32, NavCell.headroom(cell(section, 1, 1, 1)), "two blocks of air");
        assertEquals(40, NavCell.headroom(cell(section, 2, 1, 2)), "two and a half, under a top slab");
    }

    @Test
    void lessThanHalfABlockOfRoomIsNoPlaceAtAll() {
        NavSection section =
                build(new Blocks().floor(0, STONE).put(1, 1, 1, BOTTOM_SLAB).put(1, 2, 1, TOP_SLAB));
        // the slab's top at 1.5, the top slab's bottom at 2.5: one block of room — kept
        assertEquals(16, NavCell.headroom(cell(section, 1, 1, 1)));
        NavSection tight = build(new Blocks()
                .floor(0, STONE)
                .put(1, 1, 1, CARPET)
                .put(1, 2, 1, NavBlockInfo.of(NavBlockInfo.SOLID, 16, 4) | NavBlockInfo.COLLIDES));
        // carpet top at 1 + 1/16, ceiling at 2 + 4/16: 19/16 — kept; with the ceiling at 1 + 6/16 it would not be
        assertEquals(19, NavCell.headroom(cell(tight, 1, 1, 1)));
        // soul sand's top at 1 + 14/16 under stone at 2: two sixteenths of room
        NavSection none =
                build(new Blocks().floor(0, STONE).put(1, 1, 1, SOUL_SAND).put(1, 2, 1, STONE));
        noCell(none, 1, 1, 1);
    }

    @Test
    void halfABlockOfRoomIsTheLeastThatIsKept() {
        NavSection half =
                build(new Blocks().floor(0, STONE).put(1, 1, 1, BOTTOM_SLAB).put(1, 2, 1, STONE));
        assertEquals(NavSectionBuilder.MIN_HEADROOM, NavCell.headroom(cell(half, 1, 1, 1)));
        NavSection less = build(new Blocks()
                .floor(0, STONE)
                .put(1, 1, 1, NavBlockInfo.of(NavBlockInfo.SOLID, 9, 0) | NavBlockInfo.COLLIDES)
                .put(1, 2, 1, STONE));
        noCell(less, 1, 1, 1);
    }

    @Test
    void aShutGateOverheadIsACeilingAndAnOpenOneIsNot() {
        NavSection shut = build(new Blocks().floor(0, STONE).put(2, 3, 2, SHUT_GATE));
        assertEquals(32, NavCell.headroom(cell(shut, 2, 1, 2)), "a head meets its bars");
        NavSection open = build(new Blocks().floor(0, STONE).put(2, 3, 2, OPEN_GATE));
        assertTrue(NavCell.headroom(cell(open, 2, 1, 2)) > 32);
    }

    @Test
    void somethingTheHookSaysToKeepOutOfIsNeitherRoomNorRoof() {
        long avoid = NavBlockInfo.of(NavBlockInfo.AVOID, 0, 0);
        NavSection section =
                build(new Blocks().floor(0, STONE).put(4, 1, 4, avoid).put(6, 3, 6, avoid));
        noCell(section, 4, 1, 4);
        noCell(section, 4, 2, 4);
        assertEquals(32, NavCell.headroom(cell(section, 6, 1, 6)), "and nobody puts their head in it either");
    }

    // ---- sections are not islands ----

    @Test
    void theFloorOfTheBottomLayerIsTheTopOfTheSectionBelow() {
        NavSection section = build(new Blocks().floor(-1, STONE));
        assertEquals(0, NavCell.floor(cell(section, 8, 0, 8)));
    }

    @Test
    void headroomReachesIntoTheSectionAbove() {
        NavSection section = build(new Blocks().floor(14, STONE).put(9, 20, 9, STONE));
        assertEquals((20 - 15) * 16, NavCell.headroom(cell(section, 9, 15, 9)));
    }

    @Test
    void aColumnCanHoldSeveralFloors() {
        NavSection section = build(new Blocks().floor(0, STONE).floor(5, STONE));
        assertEquals(4 * 16, NavCell.headroom(cell(section, 0, 1, 0)), "the cave floor, four blocks of room");
        cell(section, 0, 6, 0);
        assertEquals(2, section.columnEnd(0, 0) - section.columnStart(0, 0));
    }

    // ---- what is underfoot, and around ----

    @Test
    void theStairsProfileIsTheFloorsAndOnlyWhenItIsTheFloor() {
        long stairs = NavBlockInfo.withProfile(NavBlockInfo.of(NavBlockInfo.SOLID, 16, 0) | NavBlockInfo.COLLIDES, 5);
        NavSection section = build(new Blocks().floor(0, STONE).put(4, 1, 4, stairs));
        assertEquals(5, NavCell.profile(cell(section, 4, 2, 4)), "standing on the stairs carries their profile");
        assertEquals(0, NavCell.profile(cell(section, 5, 1, 5)), "standing on stone does not");
    }

    @Test
    void theWorstDangerAroundWinsNotTheFirstFound() {
        NavSection section =
                build(new Blocks().floor(0, STONE).put(3, 1, 4, CACTUS).put(5, 1, 4, LAVA));
        assertEquals(
                NavAreas.DANGER_FIRE.index(),
                NavCell.area(cell(section, 4, 1, 4)),
                "lava on one side beats a cactus on the other, whichever the scan meets first");
        assertEquals(NavAreas.DANGER_OTHER.index(), NavCell.area(cell(section, 2, 1, 4)), "only the cactus near here");
        assertEquals(NavAreas.DEFAULT.index(), NavCell.area(cell(section, 8, 1, 8)), "nothing near here");
    }

    @Test
    void theWorstOfWhatIsUnderfootAndWhatIsAroundWins() {
        NavSection section = build(new Blocks()
                .floor(0, STONE)
                .put(4, 1, 4, RAIL)
                .put(5, 1, 4, CACTUS)
                .put(9, 1, 9, WATER)
                .put(10, 1, 9, CACTUS));
        assertEquals(
                NavAreas.DANGER_OTHER.index(),
                NavCell.area(cell(section, 4, 1, 4)),
                "a rail next to a cactus is the cactus's danger, not just a rail");
        assertEquals(
                NavAreas.WATER.index(),
                NavCell.area(cell(section, 9, 1, 9)),
                "in water next to a cactus is the water, which vanilla's malus ranks worse");
    }

    @Test
    void aBlocksOwnAreaIsTheGroundWhereABodyStandsInItOrOnIt() {
        // what a block tag gives a block (doc 50 §5.10), honey's area standing in for an add-on's
        int own = NavAreas.STICKY_HONEY.index();
        long tall = NavBlockInfo.withArea(NavBlockInfo.of(NavBlockInfo.PLANT, 0, 0), own);
        NavSection section = build(new Blocks()
                .floor(0, STONE)
                .put(2, 0, 2, NavBlockInfo.withArea(STONE, own))
                .put(5, 1, 5, tall)
                .put(8, 2, 8, tall)
                .put(11, 1, 11, NavBlockInfo.withArea(CARPET, own))
                .put(13, 0, 13, NavBlockInfo.withArea(STONE, own))
                .put(13, 1, 13, CARPET));
        assertEquals(own, NavCell.area(cell(section, 2, 1, 2)), "on it");
        assertEquals(
                NavAreas.DEFAULT.index(),
                NavCell.area(cell(section, 13, 1, 13)),
                "under a carpet it is not what the body stands on: only burning and pricking reach through");
        assertEquals(own, NavCell.area(cell(section, 5, 1, 5)), "in it, at the feet");
        assertEquals(
                NavAreas.DEFAULT.index(),
                NavCell.area(cell(section, 8, 1, 8)),
                "a block over the body's head is not the ground it stands on");
        int over = section.hazard(section.find(8, 1, 8));
        assertEquals(own, NavCell.hazardArea(over), "but it is in the body's way, a block up");
        assertEquals(16, NavCell.hazardHeight(over));
        assertEquals(own, NavCell.area(cell(section, 11, 1, 11)), "on a carpet that has one");
        assertEquals(NavAreas.DEFAULT.index(), NavCell.area(cell(section, 4, 1, 4)), "and plain ground elsewhere");
    }

    @Test
    void aDoorsOwnAreaIsTheAreaOfOpeningItNotItsGround() {
        // an add-on's door and gate: the block table puts the area of opening them where a block's own area goes
        // (doc 50 §5.10) — a kind of move; the jump's stands in for an add-on's
        int swipe = NavAreas.JUMP.index();
        long door = NavBlockInfo.withArea(SHUT_OAK_DOOR, swipe);
        long gate = NavBlockInfo.withArea(SHUT_GATE, swipe);
        NavSection section = build(new Blocks()
                .floor(0, STONE)
                .put(5, 1, 5, door)
                .put(5, 2, 5, door | NavBlockInfo.UPPER)
                .put(7, 1, 7, gate)
                .put(9, 1, 9, SHUT_OAK_DOOR)
                .put(9, 2, 9, SHUT_OAK_DOOR | NavBlockInfo.UPPER)
                .put(11, 1, 11, NavBlockInfo.withArea(SHUT_OAK_DOOR, NavAreas.STICKY_HONEY.index()))
                .put(11, 2, 11, SHUT_OAK_DOOR | NavBlockInfo.UPPER));
        int at = section.find(5, 1, 5);
        assertEquals(swipe, section.opening(at), "the area of opening it, kept per cell");
        assertEquals(NavAreas.DEFAULT.index(), NavCell.area(section.cell(at)), "and not the ground of its doorway");
        assertEquals(0, section.hazard(at), "nor a hazard, its upper half over the feet");
        assertEquals(swipe, section.opening(section.find(7, 1, 7)), "a gate's the same");
        assertEquals(NavAreas.DEFAULT.index(), NavCell.area(section.cell(section.find(7, 1, 7))));
        assertEquals(-1, section.opening(section.find(9, 1, 9)), "a plain door is the built-in one");
        assertEquals(
                -1,
                section.opening(section.find(11, 1, 11)),
                "ground is not a way of opening anything: the built-in one stands");
        assertEquals(NavAreas.DEFAULT.index(), NavCell.area(section.cell(section.find(11, 1, 11))));
        assertEquals(-1, section.opening(section.find(3, 1, 3)), "and ground is no door");
        // the same doors, plain: nothing kept for them at all
        NavSection plain = build(new Blocks()
                .floor(0, STONE)
                .put(5, 1, 5, SHUT_OAK_DOOR)
                .put(5, 2, 5, SHUT_OAK_DOOR | NavBlockInfo.UPPER)
                .put(7, 1, 7, SHUT_GATE)
                .put(9, 1, 9, SHUT_OAK_DOOR)
                .put(9, 2, 9, SHUT_OAK_DOOR | NavBlockInfo.UPPER)
                .put(11, 1, 11, SHUT_OAK_DOOR)
                .put(11, 2, 11, SHUT_OAK_DOOR | NavBlockInfo.UPPER));
        assertEquals(section.size(), plain.size());
        assertTrue(
                section.memoryBytes() - plain.memoryBytes() >= section.size(),
                "a section of plain doors keeps no opening per cell: " + plain.memoryBytes() + " against "
                        + section.memoryBytes());
    }

    @Test
    void swimmingOrASituationIsNoWayOfOpeningADoor() {
        // what registering an openable refuses (NavAreas.isOpening), refused again here: it is asked per state
        NavSection section = build(new Blocks()
                .floor(0, STONE)
                .put(3, 1, 3, NavBlockInfo.withArea(SHUT_OAK_DOOR, NavAreas.SWIM.index()))
                .put(3, 2, 3, SHUT_OAK_DOOR | NavBlockInfo.UPPER)
                .put(7, 1, 7, NavBlockInfo.withArea(SHUT_OAK_DOOR, NavAreas.DOORWAY.index()))
                .put(7, 2, 7, SHUT_OAK_DOOR | NavBlockInfo.UPPER)
                .put(11, 1, 11, NavBlockInfo.withArea(SHUT_GATE, NavAreas.UNDERWATER.index())));
        assertEquals(-1, section.opening(section.find(3, 1, 3)), "swimming: the built-in door's opening stands");
        assertEquals(-1, section.opening(section.find(7, 1, 7)), "a doorway");
        assertEquals(-1, section.opening(section.find(11, 1, 11)), "the bottom of deep water");
    }

    @Test
    void aHazardOverTheFloorIsKeptForTheSearchToWeigh() {
        NavSection section =
                build(new Blocks().floor(0, STONE).put(3, 2, 3, COBWEB).put(7, 3, 7, COBWEB));
        int head = section.hazard(section.find(3, 1, 3));
        assertTrue(head != 0, "a cobweb a block up");
        assertEquals(NavAreas.COBWEB.index(), NavCell.hazardArea(head));
        assertEquals(16, NavCell.hazardHeight(head));
        assertEquals(48, NavCell.hazardSlow(head), "(1 - 0.25) * 64");
        assertEquals(32, NavCell.hazardHeight(section.hazard(section.find(7, 1, 7))), "two blocks up");
        assertEquals(
                NavAreas.DEFAULT.index(), NavCell.area(cell(section, 3, 1, 3)), "the cell's own ground is untouched");
        assertEquals(0, section.hazard(section.find(10, 1, 10)), "nothing over here");
    }

    @Test
    void standingInLavaIsLavaAndOnACactusIsDamage() {
        NavSection section =
                build(new Blocks().floor(0, STONE).put(4, 1, 4, LAVA).put(8, 1, 8, CACTUS));
        assertEquals(NavAreas.LAVA.index(), NavCell.area(cell(section, 4, 1, 4)));
        assertEquals(NavAreas.DAMAGE_OTHER.index(), NavCell.area(cell(section, 8, 1, 8)), "the cactus top, 15/16 up");
        assertEquals(15, NavCell.floor(cell(section, 8, 1, 8)));
    }

    @Test
    void powderSnowIsSunkIntoNotStoodOn() {
        NavSection section =
                build(new Blocks().floor(0, STONE).put(4, 1, 4, POWDER_SNOW).put(4, 2, 4, POWDER_SNOW));
        long bottom = cell(section, 4, 1, 4);
        assertEquals(NavAreas.POWDER_SNOW.index(), NavCell.area(bottom), "at the bottom, in it");
        assertEquals(6, NavCell.slow(bottom), "(1 - 0.9) * 64");
        noCell(section, 4, 2, 4);
        noCell(section, 4, 3, 4);
    }

    // ---- water ----

    @Test
    void shallowWaterIsWalkedInAndTheSurfaceOfDeepWaterIsSwum() {
        NavSection section =
                build(new Blocks().floor(0, STONE).put(7, 1, 7, WATER).put(7, 2, 7, WATER));
        long bottom = cell(section, 7, 1, 7);
        assertEquals(NavAreas.WATER.index(), NavCell.area(bottom));
        assertEquals((2 * 16 + 14 - 16 + 1) / 2, NavCell.water(bottom), "from the floor to the surface, in eighths");
        long surface = cell(section, 7, 2, 7);
        assertTrue(NavCell.has(surface, NavCell.SWIM) && NavCell.has(surface, NavCell.NO_FLOOR));
    }

    @Test
    void theFluidOverAFloorInsideItsBlockIsWhatTheBodyStandsIn() {
        NavSection section = build(new Blocks()
                .floor(0, STONE)
                .put(3, 1, 3, MUD)
                .put(3, 2, 3, WATER)
                .put(8, 1, 8, SOUL_SAND)
                .put(8, 2, 8, LAVA));
        long mud = cell(section, 3, 1, 3);
        assertEquals(NavAreas.WATER.index(), NavCell.area(mud), "the water over a mangrove's mud");
        assertEquals((2 * 16 + 14 - (16 + 14) + 1) / 2, NavCell.water(mud), "from the mud's top to the surface");
        assertTrue(NavCell.has(mud, NavCell.SWIM), "a block of water over it is deep enough to swim");
        assertEquals(
                NavAreas.LAVA.index(), NavCell.area(cell(section, 8, 1, 8)), "the lava over the nether's soul sand");
    }

    // ---- what a body holds on to ----

    @Test
    void aLadderColumnIsClimbedAllTheWayUp() {
        Blocks blocks = new Blocks().floor(0, STONE);
        for (int y = 1; y <= 4; y++) {
            blocks.put(6, y, 6, LADDER);
        }
        NavSection section = build(blocks);
        long foot = cell(section, 6, 1, 6);
        assertTrue(NavCell.has(foot, NavCell.CLIMB));
        assertFalse(NavCell.has(foot, NavCell.NO_FLOOR), "the bottom rung has the ground under it");
        for (int y = 2; y <= 4; y++) {
            long rung = cell(section, 6, y, 6);
            assertTrue(NavCell.has(rung, NavCell.CLIMB) && NavCell.has(rung, NavCell.NO_FLOOR), "rung " + y);
        }
        noCell(section, 6, 5, 6); // above the top rung there is nothing to hold or stand on: a body steps off sideways
    }

    @Test
    void anOpenTrapdoorOverALadderOfItsFacingIsAHatchAndAnyOtherIsAWall() {
        Blocks blocks = new Blocks().floor(0, STONE);
        for (int y = 1; y <= 3; y++) {
            blocks.put(6, y, 6, LADDER_NORTH).put(9, y, 9, LADDER_NORTH);
        }
        blocks.put(6, 4, 6, OPEN_TRAPDOOR_NORTH)
                .put(9, 4, 9, NavBlockInfo.withFacing(OPEN_TRAPDOOR_NORTH, 0))
                .put(12, 1, 12, OPEN_TRAPDOOR_NORTH);
        NavSection section = build(blocks);
        long hatch = cell(section, 6, 4, 6);
        assertTrue(
                NavCell.has(hatch, NavCell.CLIMB) && NavCell.has(hatch, NavCell.NO_FLOOR),
                "climbed through, as NeoForge's makesOpenTrapdoorAboveClimbable says");
        noCell(section, 9, 4, 9); // facing the other way: no ladder under it as far as the game is concerned
        noCell(section, 12, 1, 12); // standing open on the ground: a panel nobody walks into
        noCell(section, 12, 2, 12); // or stands on
    }

    @Test
    void aDoorCellKnowsItsDoorAndWhichWayItIsPassed() {
        Blocks blocks = new Blocks()
                .floor(0, STONE)
                .put(4, 1, 4, SHUT_OAK_DOOR)
                .put(4, 2, 4, SHUT_OAK_DOOR | NavBlockInfo.UPPER)
                .put(9, 1, 9, OPEN_GATE);
        NavSection section = build(blocks);
        long door = cell(section, 4, 1, 4);
        assertTrue(NavCell.has(door, NavCell.DOOR) && NavCell.has(door, NavCell.BY_HAND));
        assertFalse(NavCell.has(door, NavCell.OPEN));
        assertTrue(NavCell.has(door, NavCell.AXIS_X), "facing east: walked through along x");
        assertEquals(
                (1 + NavSectionBuilder.HEADROOM_REACH + 1) * 16 - 16,
                NavCell.headroom(door),
                "the door's own halves are no ceiling");
        noCell(section, 4, 2, 4);
        long gate = cell(section, 9, 1, 9);
        assertTrue(NavCell.has(gate, NavCell.GATE) && NavCell.has(gate, NavCell.OPEN));
        assertFalse(NavCell.has(gate, NavCell.AXIS_X), "facing south: along z");
        NavSection north =
                build(new Blocks().floor(0, STONE).put(4, 1, 4, NavBlockInfo.withFacing(SHUT_OAK_DOOR, NORTH)));
        assertFalse(NavCell.has(cell(north, 4, 1, 4), NavCell.AXIS_X), "facing north: along z");
        NavSection west = build(new Blocks().floor(0, STONE).put(4, 1, 4, NavBlockInfo.withFacing(SHUT_OAK_DOOR, 1)));
        assertTrue(NavCell.has(cell(west, 4, 1, 4), NavCell.AXIS_X), "facing west: along x");
    }

    @Test
    void aCellNextToAnUnloadedChunkSaysSo() {
        Blocks blocks = new Blocks().floor(0, STONE).put(0, 1, 9, WATER);
        blocks.unknownWest = true;
        NavSection section = build(blocks);
        assertTrue(NavCell.has(cell(section, 0, 1, 5), NavCell.EDGE_UNKNOWN));
        assertFalse(NavCell.has(cell(section, 1, 1, 5), NavCell.EDGE_UNKNOWN));
        assertTrue(
                NavCell.has(cell(section, 0, 1, 9), NavCell.EDGE_UNKNOWN),
                "standing in water does not stop it looking around");
    }

    @Test
    void nothingToStandOnIsAnEmptySection() {
        NavSection section = build(new Blocks());
        assertTrue(section.isEmpty());
        NavSection solid =
                new NavSectionBuilder().build(0, 0, 0, 0, 0, NavEntryProfiles.flatOnly(), (x, y, z) -> STONE);
        assertTrue(solid.isEmpty(), "inside stone there is nowhere to be either");
    }

    // ---- entry profiles ----

    /** A bottom stair facing north: its high half at the north (z 0–7), its step at the south. */
    private static int[] northStair() {
        int[] tops = new int[256];
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                tops[z * 16 + x] = z < 8 ? 16 : 8;
            }
        }
        return tops;
    }

    @Test
    void aStairIsTwoHalfStepsFromItsFrontAndOneWholeStepElsewhere() {
        NavEntryProfiles.Interner interner = new NavEntryProfiles.Interner();
        int id = interner.intern(NavEntryProfiles.profileOf(northStair()));
        NavEntryProfiles profiles = interner.build();
        assertEquals(8, profiles.entryLow(id, NavEntryProfiles.SOUTH), "the step is half a block below the top");
        assertEquals(8, profiles.maxInnerRise(id, NavEntryProfiles.SOUTH), "then half a block more");
        assertEquals(0, profiles.entryLow(id, NavEntryProfiles.NORTH), "from the back: the whole height at once");
        assertEquals(0, profiles.maxInnerRise(id, NavEntryProfiles.NORTH));
        assertEquals(
                0, profiles.entryLow(id, NavEntryProfiles.EAST), "from a side the edge already holds the high half");
    }

    @Test
    void anInsetTopIsFlatNotARiseFromNothing() {
        int[] honey = new int[256];
        Arrays.fill(honey, -1);
        for (int z = 1; z < 15; z++) {
            for (int x = 1; x < 15; x++) {
                honey[z * 16 + x] = 15;
            }
        }
        assertEquals(0L, NavEntryProfiles.profileOf(honey), "an empty edge row is a hole, not a step at 0");
        int[] full = new int[256];
        Arrays.fill(full, 16);
        assertEquals(0L, NavEntryProfiles.profileOf(full));
    }

    @Test
    void equalProfilesAreShared() {
        NavEntryProfiles.Interner interner = new NavEntryProfiles.Interner();
        int a = interner.intern(NavEntryProfiles.profileOf(northStair()));
        int b = interner.intern(NavEntryProfiles.profileOf(northStair()));
        assertEquals(a, b);
        assertEquals(0, interner.intern(0L), "flat is always 0");
    }

    @Test
    void sectionKeysAreMinecraftsSectionPos() {
        long key = NavSection.key(-3, -4, 1_000_000);
        assertEquals(-3, NavSection.keyX(key));
        assertEquals(-4, NavSection.keyY(key));
        assertEquals(1_000_000, NavSection.keyZ(key));
    }
}
