package com.lowdragmc.entitystudio.core.navigation;

import java.util.Arrays;

/**
 * Turns one section's blocks into its cells — doc 50 §4.14.
 *
 * <p>Pure: it reads {@link NavBlockInfo}s through a {@link NavBlockSource} and knows nothing about Minecraft, which is
 * what lets it run on a worker and be tested without a world. One instance per worker thread: it keeps its scratch
 * arrays between sections and is not safe to share.
 *
 * <p>The rules, per block of the section:
 *
 * <ol>
 *   <li>Where is the floor? In the block itself when the block's collision stops short of its top
 *       ({@link NavBlockInfo#isFloorInside}: a slab, a carpet, a snow layer, a floating dripleaf) — or
 *       higher, when the block below reaches into this one (a carpet on a fence stands as high as the
 *       fence). Otherwise, when a body can stand in the block ({@link NavBlockInfo#isBodyPassable}), on the
 *       block below — if that one's top reaches into this block (a full block: floor 0; a fence: 8/16). A
 *       block whose top stops lower holds its own cell instead. No floor and something to hold on to — a
 *       ladder, scaffolding, an open trapdoor over a ladder of its facing, the surface of deep water —
 *       still makes a cell, marked {@link NavCell#NO_FLOOR}.</li>
 *   <li>How much room is above it? Up to the first thing a head hits
 *       ({@link NavBlockInfo#obstructionBottom}), at most {@link #HEADROOM_REACH} blocks. Less than
 *       {@link #MIN_HEADROOM} and it is no place at all. On the way up, everything that hurts or holds
 *       a body back — a cobweb at head height, fire, powder snow — is noted with its height
 *       ({@link NavSection#hazard}); whether a body meets one is the search's question.</li>
 *   <li>What is the body standing in? The fluid from the body's lowest part up: from the floor's own
 *       block when it holds fluid, otherwise from the block above a floor inside its block — the water over
 *       a mangrove's mud, the lava over the nether's soul sand.</li>
 *   <li>What ground is it? The worst of everything that applies ({@link #worse}): what the body is in,
 *       what it stands on — and, under a floor thinner than vanilla's step-on probe, the block under that —
 *       and the worst danger among the 24 neighbours (vanilla's {@code checkNeighbourBlocks}, but the worst
 *       rather than the first found: doc 50 §4.9 ③).</li>
 * </ol>
 */
public final class NavSectionBuilder {

    /** How far up headroom is measured, in blocks — and so how far above a section its copy must reach. */
    public static final int HEADROOM_REACH = 8;
    /** Less room than this (sixteenths) and nothing fits: half a block. */
    public static final int MIN_HEADROOM = 8;
    /** Water this deep above a floor (eighths) and the mover swims — Minecraft's 0.6 rounded up (doc 50 R5). */
    public static final int SWIM_DEPTH = 5;
    /**
     * Under a floor this thin (sixteenths) the block below still slows a body: Minecraft takes the speed of
     * the block half a block under an entity's feet when its own is 1.
     */
    private static final int SPEED_PROBE = 8;
    /** And under one this thin, still burns or pricks it: the step-on probe is 0.2 below. */
    private static final int STEP_ON_PROBE = 4;

    private long[] cells = new long[1024];
    /** Per cell built, where its hazards start in {@link #hazardList}; one more at the end. */
    private int[] hazardStarts = new int[1025];

    private int[] hazardList = new int[64];
    private int hazardCount;
    private byte[] openings = new byte[1024];
    private final char[] columns = new char[257];
    /** Whether the danger scan of the cell being built met a block nobody knows. */
    private boolean sawUnknown;
    /** The hazards the cell being built has over its floor, lowest first, and how many. */
    private int[] hazard = new int[NavSectionBuilder.HEADROOM_REACH];

    private int hazards;
    /** The area of opening the door or gate the cell being built is in, an add-on's, or −1. */
    private int opening;
    /** The areas' priorities, by number, as they were when this build began ({@link NavAreas#priorities}). */
    private int[] ranks = NavAreas.priorities();
    /** The modifiers over the section being built, and its first block. */
    private NavModifier[] modifiers = NavModifier.NONE;

    private int originX;
    private int originY;
    private int originZ;
    private final NavRegionBuilder regionBuilder = new NavRegionBuilder();

    /**
     * Builds section ({@code sx}, {@code sy}, {@code sz}).
     *
     * @param version    the change clock the copy was taken at
     * @param generation the block table the infos came from
     * @param profiles   that table's entry profiles, which the infos' profile indices are into
     */
    public NavSection build(
            int sx, int sy, int sz, long version, int generation, NavEntryProfiles profiles, NavBlockSource src) {
        return build(sx, sy, sz, version, generation, profiles, src, NavModifier.NONE);
    }

    /**
     * Builds section ({@code sx}, {@code sy}, {@code sz}) with {@code modifiers} laid over its cells and its volume —
     * those touching it, in {@link NavModifier#ORDER} (doc 60 §3.1).
     */
    public NavSection build(
            int sx,
            int sy,
            int sz,
            long version,
            int generation,
            NavEntryProfiles profiles,
            NavBlockSource src,
            NavModifier[] modifiers) {
        ranks = NavAreas.priorities();
        this.modifiers = modifiers;
        originX = sx << 4;
        originY = sy << 4;
        originZ = sz << 4;
        int count = 0;
        hazardCount = 0;
        boolean anyOpening = false;
        for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                columns[lz << 4 | lx] = (char) count;
                for (int ly = 0; ly < 16; ly++) {
                    long cell = cellAt(src, lx, ly, lz);
                    if (cell == 0L) {
                        continue;
                    }
                    if (count == cells.length) {
                        cells = Arrays.copyOf(cells, count * 2);
                        hazardStarts = Arrays.copyOf(hazardStarts, count * 2 + 1);
                        openings = Arrays.copyOf(openings, count * 2);
                    }
                    hazardStarts[count] = hazardCount;
                    if (hazardCount + hazards > hazardList.length) {
                        hazardList = Arrays.copyOf(hazardList, Math.max(hazardList.length * 2, hazardCount + hazards));
                    }
                    System.arraycopy(hazard, 0, hazardList, hazardCount, hazards);
                    hazardCount += hazards;
                    openings[count] = (byte) (opening + 1);
                    anyOpening |= opening >= 0;
                    cells[count++] = cell;
                }
            }
        }
        columns[256] = (char) count;
        NavVolume volume = NavVolume.build(src).closedBy(modifiers, originX, originY, originZ);
        if (count == 0) {
            return NavSection.empty(sx, sy, sz, version, generation, volume);
        }
        NavSection section = new NavSection(
                sx,
                sy,
                sz,
                version,
                generation,
                profiles,
                Arrays.copyOf(cells, count),
                columns.clone(),
                hazardCount != 0 ? startsOf(count) : null,
                hazardCount != 0 ? Arrays.copyOf(hazardList, hazardCount) : null,
                anyOpening ? Arrays.copyOf(openings, count) : null,
                NavRegions.EMPTY,
                volume);
        // grouped here, on the worker, from its own cells: published together, never one without the other
        return section.withRegions(regionBuilder.build(section));
    }

    /** Where each of the {@code count} cells' hazards start in the list, and its end after the last. */
    private int[] startsOf(int count) {
        int[] starts = Arrays.copyOf(hazardStarts, count + 1);
        starts[count] = hazardCount;
        return starts;
    }

    /**
     * The cell whose feet are in block ({@code lx}, {@code ly}, {@code lz}), or 0 when there is none; its hazards, if
     * any, are left in {@link #hazard}. 0 is never a real cell: every real one has headroom of at least
     * {@link #MIN_HEADROOM}, which sets a bit.
     */
    long cellAt(NavBlockSource src, int lx, int ly, int lz) {
        hazards = 0;
        opening = -1;
        long feet = src.info(lx, ly, lz);
        if (NavBlockInfo.isUnknown(feet)) {
            return 0L;
        }
        long below = src.info(lx, ly - 1, lz);
        int kind = NavBlockInfo.kind(feet);
        int floor;
        long support;
        boolean supported;
        boolean floorInside = false;
        long flags = 0;
        if (isHatch(feet, below)) {
            // an open trapdoor over a ladder of its facing: climbed through, as NeoForge's
            // makesOpenTrapdoorAboveClimbable says, though its panel stops anybody walking in
            floor = 0;
            support = 0L;
            supported = false;
            flags |= NavCell.NO_FLOOR | NavCell.CLIMB;
        } else if (NavBlockInfo.isFloorInside(feet)) {
            int fromBelow = NavBlockInfo.supportTop(below) - 16;
            floor = Math.max(NavBlockInfo.top(feet), fromBelow);
            support = fromBelow > NavBlockInfo.top(feet) ? below : feet;
            supported = true;
            floorInside = support == feet;
        } else if (NavBlockInfo.isBodyPassable(feet)) {
            int top = NavBlockInfo.supportTop(below);
            if (top >= 16) {
                floor = top - 16;
                support = below;
                supported = true;
            } else if (kind == NavBlockInfo.CLIMBABLE || kind == NavBlockInfo.SCAFFOLDING) {
                floor = 0;
                support = 0L;
                supported = false;
                flags |= NavCell.NO_FLOOR;
            } else if (NavBlockInfo.fluid(feet) == NavBlockInfo.FLUID_WATER
                    && NavBlockInfo.fluid(src.info(lx, ly + 1, lz)) != NavBlockInfo.FLUID_WATER) {
                // the surface of water too deep to stand in: a body floats here, its head out
                floor = 0;
                support = 0L;
                supported = false;
                flags |= NavCell.NO_FLOOR | NavCell.SWIM;
            } else {
                return 0L;
            }
        } else {
            return 0L;
        }

        int floorAbs = ly * 16 + floor;
        int headroom = -1;
        for (int y = ly + 1; y <= ly + HEADROOM_REACH; y++) {
            long above = src.info(lx, y, lz);
            if (NavBlockInfo.isUnknown(above)) {
                break;
            }
            int obstruction = NavBlockInfo.obstructionBottom(above);
            if (obstruction >= 0) {
                headroom = y * 16 + obstruction - floorAbs;
                break;
            }
            // every one, not only the first: what a body meets depends on how high over this floor it is — a
            // berry bush at a body's feet hid the cobweb at its chest, and one hanging over the floor is above both
            noteHazard(above, y * 16 - floorAbs);
        }
        if (headroom < 0) {
            // nothing within reach: at least everything that was looked at, and no more is claimed —
            // an agent taller than the reach is told no rather than told a guess
            headroom = (ly + HEADROOM_REACH + 1) * 16 - floorAbs;
        }
        if (headroom < MIN_HEADROOM) {
            hazards = 0;
            return 0L;
        }
        int kept = 0;
        for (int h = 0; h < hazards; h++) {
            if (NavCell.hazardHeight(hazard[h]) < headroom) {
                hazard[kept++] = hazard[h];
            }
        }
        hazards = kept;

        switch (kind) {
            case NavBlockInfo.CLIMBABLE -> flags |= NavCell.CLIMB;
            case NavBlockInfo.SCAFFOLDING -> flags |= NavCell.SCAFFOLD;
            case NavBlockInfo.DOOR ->
                flags |= NavCell.DOOR
                        | passage(feet)
                        | (NavBlockInfo.has(feet, NavBlockInfo.BY_HAND) ? NavCell.BY_HAND : 0L);
            case NavBlockInfo.GATE ->
                flags |= NavCell.GATE
                        | passage(feet)
                        | (NavBlockInfo.has(feet, NavBlockInfo.BY_HAND) ? NavCell.BY_HAND : 0L);
            default -> {}
        }
        if (kind == NavBlockInfo.DOOR || kind == NavBlockInfo.GATE) {
            // a door's or gate's own area is the area of opening it, an add-on's — never ground (doc 50 §5.10); only
            // one that may be (NavAreas.isOpening), as registering checks — and the openable is asked again per state
            int own = NavBlockInfo.area(feet);
            opening = own >= 0 && NavAreas.isOpening(NavAreas.byIndex(own)) ? own : -1;
        }

        // what the body stands in: fluid from its lowest part up
        int base = floorInside && NavBlockInfo.fluid(feet) == NavBlockInfo.FLUID_NONE ? ly + 1 : ly;
        int fluid = NavBlockInfo.fluid(src.info(lx, base, lz));
        int water8 = 0;
        if (fluid == NavBlockInfo.FLUID_WATER) {
            int surface = floorAbs;
            for (int y = base; y <= ly + HEADROOM_REACH; y++) {
                long at = src.info(lx, y, lz);
                if (NavBlockInfo.fluid(at) != NavBlockInfo.FLUID_WATER) {
                    break;
                }
                surface = y * 16 + NavBlockInfo.fluidHeight(at);
            }
            water8 = Math.max(0, (surface - floorAbs + 1) / 2);
            if (water8 >= SWIM_DEPTH) {
                flags |= NavCell.SWIM;
            }
        }

        sawUnknown = false;
        long thinOver = supported && support == feet && floor < STEP_ON_PROBE ? below : 0L;
        int area = area(src, feet, supported ? support : 0L, thinOver, fluid, lx, ly, lz);
        if (modifiers.length != 0) {
            // with what the blocks made of it, a hazard overhead included
            int x = originX + lx;
            int z = originZ + lz;
            int floor16 = (originY << 4) + floorAbs;
            area = NavModifier.apply(modifiers, area, x, floor16, z);
            for (int h = 0; h < hazards; h++) {
                int over = hazard[h];
                hazard[h] = NavCell.hazard(
                        NavModifier.apply(modifiers, NavCell.hazardArea(over), x, floor16, z),
                        NavCell.hazardHeight(over),
                        NavCell.hazardSlow(over));
            }
        }
        if (sawUnknown) {
            flags |= NavCell.EDGE_UNKNOWN;
        }
        int slow = NavBlockInfo.slow(feet);
        if (slow == 0 && supported) {
            slow = NavBlockInfo.slow(support);
            if (slow == 0 && support == feet && floor <= SPEED_PROBE) {
                slow = NavBlockInfo.slow(below);
            }
        }
        int profile = supported ? NavBlockInfo.profile(support) : 0;
        return NavCell.of(NavCell.index(lx, ly, lz), floor, headroom, area, profile, water8, slow, flags);
    }

    /** An open trapdoor right over a ladder that faces the same way. */
    private static boolean isHatch(long feet, long below) {
        return NavBlockInfo.kind(feet) == NavBlockInfo.TRAPDOOR
                && NavBlockInfo.has(feet, NavBlockInfo.OPEN)
                && NavBlockInfo.has(below, NavBlockInfo.LADDER)
                && !NavBlockInfo.isUnknown(below)
                && NavBlockInfo.facing(below) == NavBlockInfo.facing(feet);
    }

    /** A block above the floor that hurts or holds a body back, if it is that, noted after those under it. */
    private void noteHazard(long info, int height16) {
        int area =
                switch (NavBlockInfo.kind(info)) {
                    case NavBlockInfo.COBWEB -> NavAreas.COBWEB.index();
                    case NavBlockInfo.POWDER_SNOW -> NavAreas.POWDER_SNOW.index();
                    case NavBlockInfo.BURNING ->
                        NavBlockInfo.fluid(info) == NavBlockInfo.FLUID_LAVA
                                ? NavAreas.LAVA.index()
                                : NavAreas.DAMAGE_FIRE.index();
                    case NavBlockInfo.DAMAGING -> NavAreas.DAMAGE_OTHER.index();
                    case NavBlockInfo.CAUTIOUS -> NavAreas.CAUTIOUS.index();
                    default -> NavBlockInfo.fluid(info) == NavBlockInfo.FLUID_LAVA ? NavAreas.LAVA.index() : -1;
                };
        // a block an add-on gave an area of its own, in the body's way (doc 50 §5.10)
        int own = ownGround(info);
        if (own >= 0) {
            area = area < 0 ? own : worse(area, own);
        }
        if (area >= 0) {
            hazard[hazards++] = NavCell.hazard(area, height16, NavBlockInfo.slow(info));
        }
    }

    /** The ground a block tag gave the block, or −1 — a door's or gate's own area is the area of opening it instead. */
    private static int ownGround(long info) {
        int kind = NavBlockInfo.kind(info);
        return kind == NavBlockInfo.DOOR || kind == NavBlockInfo.GATE ? -1 : NavBlockInfo.area(info);
    }

    /** A door or gate's open state and the axis a body passes through it along — its facing's axis. */
    private static long passage(long info) {
        long flags = NavBlockInfo.has(info, NavBlockInfo.OPEN) ? NavCell.OPEN : 0L;
        int facing = NavBlockInfo.facing(info);
        // Minecraft's 2D data values: 0 south, 1 west, 2 north, 3 east — west and east face along x
        if (facing == 1 || facing == 3) {
            flags |= NavCell.AXIS_X;
        }
        return flags;
    }

    /**
     * Which of two areas a cell is: the one of higher {@link NavArea#priority} — for the built-in ground, by
     * vanilla's malus: what no agent enters by default first, then the most expensive.
     */
    private int worse(int a, int b) {
        return NavAreas.priority(ranks, b) > NavAreas.priority(ranks, a) ? b : a;
    }

    /**
     * What the body's own blocks make of the ground: the feet's, the support's, a thin floor's underside — and an area
     * an add-on gave the block, in the feet or underfoot (doc 50 §5.10).
     */
    private int areaOfBlock(long info, boolean feet, boolean underfoot) {
        if (info == 0L) {
            return NavAreas.DEFAULT.index();
        }
        int area =
                switch (NavBlockInfo.kind(info)) {
                    case NavBlockInfo.BURNING -> NavAreas.DAMAGE_FIRE.index();
                    case NavBlockInfo.DAMAGING -> NavAreas.DAMAGE_OTHER.index();
                    case NavBlockInfo.HONEY -> NavAreas.STICKY_HONEY.index();
                    case NavBlockInfo.CAUTIOUS -> NavAreas.CAUTIOUS.index();
                    case NavBlockInfo.POWDER_SNOW -> feet ? NavAreas.POWDER_SNOW.index() : NavAreas.DEFAULT.index();
                    case NavBlockInfo.COBWEB -> feet ? NavAreas.COBWEB.index() : NavAreas.DEFAULT.index();
                    case NavBlockInfo.RAIL -> feet ? NavAreas.RAIL.index() : NavAreas.DEFAULT.index();
                    case NavBlockInfo.TRAPDOOR -> underfoot ? NavAreas.TRAPDOOR.index() : NavAreas.DEFAULT.index();
                    default -> NavAreas.DEFAULT.index();
                };
        int own = ownGround(info);
        return own >= 0 && (feet || underfoot) ? worse(area, own) : area;
    }

    private int area(NavBlockSource src, long feet, long support, long thinOver, int fluid, int lx, int ly, int lz) {
        int area = areaOfBlock(feet, true, support == feet);
        if (support != feet) {
            area = worse(area, areaOfBlock(support, false, true));
        }
        if (thinOver != 0L && !NavBlockInfo.isUnknown(thinOver)) {
            area = worse(area, areaOfBlock(thinOver, false, false));
        }
        if (fluid == NavBlockInfo.FLUID_LAVA) {
            area = worse(area, NavAreas.LAVA.index());
        } else if (fluid == NavBlockInfo.FLUID_WATER) {
            area = worse(area, NavAreas.WATER.index());
        }
        int worst = NavBlockInfo.DANGER_NONE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                for (int dy = -1; dy <= 1; dy++) {
                    long near = src.info(lx + dx, ly + dy, lz + dz);
                    if (NavBlockInfo.isUnknown(near)) {
                        sawUnknown = true;
                        continue;
                    }
                    worst = Math.max(worst, NavBlockInfo.danger(near));
                }
            }
        }
        int danger =
                switch (worst) {
                    case NavBlockInfo.DANGER_FIRE -> NavAreas.DANGER_FIRE.index();
                    case NavBlockInfo.DANGER_OTHER -> NavAreas.DANGER_OTHER.index();
                    case NavBlockInfo.DANGER_CAUTIOUS -> NavAreas.CAUTIOUS.index();
                    case NavBlockInfo.DANGER_WATER -> NavAreas.WATER_BORDER.index();
                    default -> NavAreas.DEFAULT.index();
                };
        return worse(area, danger);
    }
}
