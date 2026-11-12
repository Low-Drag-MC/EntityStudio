package com.lowdragmc.entitystudio.core.navigation;

import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A box that changes the ground's area</b> — Unreal's {@code FAreaNavModifier} (doc 60 §3.1): every cell whose floor
 * is in it becomes {@link #area()} — or, with {@link #replace()} set, every cell in it that was that area. Baked into
 * the cells as a section is built; a box whose area nobody may walk ({@link NavArea#flags} 0: {@link NavAreas#NULL})
 * also closes the blocks it covers to bodies that fly or swim ({@link NavVolume#closedBy}).
 *
 * <p>Where several meet, Unreal's order ({@code ARecastNavMesh::SortAreasForGenerator}): those that give their area
 * before those that replace one, each cheapest area first by cost, then by entering cost — the dearest is laid last
 * and wins. Then by area number, so the same boxes always make the same cells. What the blocks made a cell, unless
 * plain ground, takes its place in that order too ({@link #apply}).
 *
 * <p>What it covers, as Recast marks a box: the columns it overlaps; the floors from a sixteenth under its bottom —
 * Unreal's one cell height — to its top, and with {@link #includesAgentHeight()} from a body's height under its bottom,
 * the ground under something hanging overhead. ⚠️ One height for every body, {@link NavAgent#HUMANOID}'s: Unreal
 * builds a navmesh per kind of agent and lowers each by its own; one set of cells serves every body here. Not
 * widened by a body's radius as Recast's is: a body here reads every cell it stands over.
 */
public final class NavModifier {

    /** No modifiers. */
    public static final NavModifier[] NONE = new NavModifier[0];
    /** Unreal's {@code SortAreasForGenerator}, with the area number last. */
    public static final Comparator<NavModifier> ORDER = Comparator.comparing((NavModifier m) -> m.replace >= 0)
            .thenComparing((a, b) -> compareAreas(a.area, b.area))
            .thenComparingInt(m -> m.replace);

    private final double minX;
    private final double minY;
    private final double minZ;
    private final double maxX;
    private final double maxY;
    private final double maxZ;
    private final int area;
    private final int replace;
    private final boolean includesAgentHeight;

    // the blocks and floors it covers, worked out once
    private final int x0;
    private final int x1;
    private final int z0;
    private final int z1;
    private final int y0;
    private final int y1;
    private final int floor0;
    private final int floor1;

    /**
     * @param area                the area it gives — ground, not a move
     * @param replace             the area it replaces, or −1 to give its own to every cell in it
     * @param includesAgentHeight whether the floors a body's height under it are in it too — Unreal's
     *                            {@code bIncludeAgentHeight}
     * @throws IllegalArgumentException for a move ({@link NavArea#isMove}): a cell's area is ground
     */
    public NavModifier(
            double minX,
            double minY,
            double minZ,
            double maxX,
            double maxY,
            double maxZ,
            NavArea area,
            @Nullable NavArea replace,
            boolean includesAgentHeight) {
        if (area.isMove() || replace != null && replace.isMove()) {
            throw new IllegalArgumentException(
                    "a navigation modifier gives ground, not a move: " + area + " / " + replace);
        }
        this.minX = Math.min(minX, maxX);
        this.minY = Math.min(minY, maxY);
        this.minZ = Math.min(minZ, maxZ);
        this.maxX = Math.max(minX, maxX);
        this.maxY = Math.max(minY, maxY);
        this.maxZ = Math.max(minZ, maxZ);
        this.area = area.index();
        this.replace = replace == null ? -1 : replace.index();
        this.includesAgentHeight = includesAgentHeight;
        this.x0 = (int) Math.floor(this.minX);
        this.x1 = Math.max(x0, (int) Math.ceil(this.maxX) - 1);
        this.z0 = (int) Math.floor(this.minZ);
        this.z1 = Math.max(z0, (int) Math.ceil(this.maxZ) - 1);
        this.y0 = (int) Math.floor(this.minY);
        this.y1 = Math.max(y0, (int) Math.ceil(this.maxY) - 1);
        this.floor0 = (int) Math.ceil(this.minY * 16) - 1 - (includesAgentHeight ? NavAgent.HUMANOID.height16() : 0);
        this.floor1 = (int) Math.floor(this.maxY * 16);
    }

    public double minX() {
        return minX;
    }

    public double minY() {
        return minY;
    }

    public double minZ() {
        return minZ;
    }

    public double maxX() {
        return maxX;
    }

    public double maxY() {
        return maxY;
    }

    public double maxZ() {
        return maxZ;
    }

    /** The number of the area it gives. */
    public int area() {
        return area;
    }

    /** The number of the area it replaces, or −1 when it gives its own to every cell in it. */
    public int replace() {
        return replace;
    }

    public boolean includesAgentHeight() {
        return includesAgentHeight;
    }

    /** Whether it closes the blocks it covers to bodies that fly or swim, where it is the dearest giving its own. */
    public boolean closes() {
        return replace < 0 && NavAreas.byIndex(area).flags() == 0;
    }

    /** Whether the cell of column ({@code x}, {@code z}) whose floor is {@code floor16} sixteenths up is in it. */
    public boolean coversFloor(int x, int floor16, int z) {
        return x >= x0 && x <= x1 && z >= z0 && z <= z1 && floor16 >= floor0 && floor16 <= floor1;
    }

    /** Whether block ({@code x}, {@code y}, {@code z}) is in it. */
    public boolean coversBlock(int x, int y, int z) {
        return x >= x0 && x <= x1 && z >= z0 && z <= z1 && y >= y0 && y <= y1;
    }

    /** The lowest block it reaches — a floor's in it or a block in it, whichever is lower. */
    public int lowestY() {
        return Math.min(y0, Math.floorDiv(floor0, 16));
    }

    /** The highest block it reaches — a floor's in it or a block in it, whichever is higher. */
    public int highestY() {
        return Math.max(y1, Math.floorDiv(floor1, 16));
    }

    /** The lowest row of blocks in it ({@link #coversBlock}). */
    public int lowestBlockY() {
        return y0;
    }

    /** The highest row of blocks in it. */
    public int highestBlockY() {
        return y1;
    }

    public int lowestX() {
        return x0;
    }

    public int highestX() {
        return x1;
    }

    public int lowestZ() {
        return z0;
    }

    public int highestZ() {
        return z1;
    }

    /** Whether anything it covers is in section ({@code sx}, {@code sy}, {@code sz}). */
    public boolean touches(int sx, int sy, int sz) {
        return x0 >> 4 <= sx
                && x1 >> 4 >= sx
                && z0 >> 4 <= sz
                && z1 >> 4 >= sz
                && lowestY() >> 4 <= sy
                && highestY() >> 4 >= sy;
    }

    /**
     * Whether it makes every cell what {@code other} makes it: the same blocks, the same floors, the same areas — a box
     * that moved within its blocks changes nothing built.
     */
    public boolean sameCells(NavModifier other) {
        return other != null
                && x0 == other.x0
                && x1 == other.x1
                && z0 == other.z0
                && z1 == other.z1
                && y0 == other.y0
                && y1 == other.y1
                && floor0 == other.floor0
                && floor1 == other.floor1
                && area == other.area
                && replace == other.replace;
    }

    /** {@code modifiers} in {@link #ORDER}, as an array. */
    public static NavModifier[] sorted(Collection<NavModifier> modifiers) {
        if (modifiers.isEmpty()) {
            return NONE;
        }
        NavModifier[] array = modifiers.toArray(NONE);
        Arrays.sort(array, ORDER);
        return array;
    }

    /**
     * The area of the cell of column ({@code x}, {@code z}) whose floor is {@code floor16} up and whose blocks made it
     * {@code area}, after {@code modifiers} — in {@link #ORDER}.
     *
     * <p>⚠️ The blocks' own area, unless it is plain ground, is laid in the same order as the boxes giving theirs: in
     * Unreal every area but the default comes from a modifier and is sorted with the rest, so a box of Obstacle on the
     * edge of lava leaves the lava lava — and one replacing lava is what makes it something else (review L3).
     */
    public static int apply(NavModifier[] modifiers, int area, int x, int floor16, int z) {
        int plain = NavAreas.DEFAULT.index();
        for (NavModifier modifier : modifiers) {
            if (!modifier.coversFloor(x, floor16, z)) {
                continue;
            }
            if (modifier.replace >= 0
                    ? modifier.replace == area
                    : area == plain || compareAreas(modifier.area, area) >= 0) {
                area = modifier.area;
            }
        }
        return area;
    }

    /** Area {@code a} against area {@code b} in {@link #ORDER}'s terms: by cost, then entering cost, then number. */
    static int compareAreas(int a, int b) {
        NavArea first = NavAreas.byIndex(a);
        NavArea second = NavAreas.byIndex(b);
        int byCost = Float.compare(first.defaultCost(), second.defaultCost());
        if (byCost != 0) {
            return byCost;
        }
        int byEntering = Float.compare(first.enteringCost(), second.enteringCost());
        return byEntering != 0 ? byEntering : Integer.compare(a, b);
    }

    @Override
    public String toString() {
        return "NavModifier[" + minX + ", " + minY + ", " + minZ + " → " + maxX + ", " + maxY + ", " + maxZ + " "
                + NavAreas.byIndex(area) + (replace < 0 ? "" : " replacing " + NavAreas.byIndex(replace)) + "]";
    }
}
