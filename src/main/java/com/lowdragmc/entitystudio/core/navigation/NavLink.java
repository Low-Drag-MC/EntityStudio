package com.lowdragmc.entitystudio.core.navigation;

import org.jetbrains.annotations.Nullable;

/**
 * A navigation link — Unreal's {@code FNavigationLink} (doc 60 §3.2): a way between two points that the ground between
 * them does not give — a gap jumped, a ledge dropped from, a teleporter, a lift. Left and right as Unreal's, the ways it
 * goes, how far each end looks for ground to stand on, the area it costs as; and for a smart link, who takes the body
 * across ({@link #custom}). Immutable; registered with a level's navigation, which numbers it.
 *
 * <p>Each end lands on a cell: of the columns within {@link #snapRadius} across, the cells whose floor is within the
 * end's height window — {@link #snapHeight} up and down (half a block when it does not use one), and for an end that
 * projects down, that far down — the cheapest area first when {@link #snapToCheapestArea}, then the nearest. The same
 * for every body, deliberately: a link is one step in the one set of cells all bodies share, and the region graph has to
 * name the very cells the search steps between (doc 50 G4a).
 */
public final class NavLink {

    /** Which ways it goes — Unreal's {@code ENavLinkDirection}. */
    public enum Direction {
        BOTH_WAYS,
        LEFT_TO_RIGHT,
        RIGHT_TO_LEFT
    }

    /** Unreal's defaults ({@code FNavigationLinkBase}): 30 cm across, 50 cm up and down, a right end projected 10 m down. */
    public static final float SNAP_RADIUS = 0.3f;

    public static final float SNAP_HEIGHT = 0.5f;
    public static final float MAX_FALL_DOWN = 10f;

    private final double leftX;
    private final double leftY;
    private final double leftZ;
    private final double rightX;
    private final double rightY;
    private final double rightZ;
    private final Direction direction;
    private final float snapRadius;
    private final float snapHeight;
    private final boolean useSnapHeight;
    private final float leftProjectHeight;
    private final float maxFallDownLength;
    private final boolean snapToCheapestArea;
    private final int area;

    @Nullable
    private final NavLinkCustom custom;

    private NavLink(Builder builder) {
        this.leftX = builder.leftX;
        this.leftY = builder.leftY;
        this.leftZ = builder.leftZ;
        this.rightX = builder.rightX;
        this.rightY = builder.rightY;
        this.rightZ = builder.rightZ;
        this.direction = builder.direction;
        this.snapRadius = builder.snapRadius;
        this.snapHeight = builder.snapHeight;
        this.useSnapHeight = builder.useSnapHeight;
        this.leftProjectHeight = builder.leftProjectHeight;
        this.maxFallDownLength = builder.maxFallDownLength;
        this.snapToCheapestArea = builder.snapToCheapestArea;
        this.area = builder.area;
        this.custom = builder.custom;
    }

    /** A link from ({@code leftX}, …) to ({@code rightX}, …), both ways, with Unreal's defaults. */
    public static Builder between(
            double leftX, double leftY, double leftZ, double rightX, double rightY, double rightZ) {
        return new Builder(leftX, leftY, leftZ, rightX, rightY, rightZ);
    }

    public double leftX() {
        return leftX;
    }

    public double leftY() {
        return leftY;
    }

    public double leftZ() {
        return leftZ;
    }

    public double rightX() {
        return rightX;
    }

    public double rightY() {
        return rightY;
    }

    public double rightZ() {
        return rightZ;
    }

    public Direction direction() {
        return direction;
    }

    public float snapRadius() {
        return snapRadius;
    }

    public float snapHeight() {
        return snapHeight;
    }

    public boolean useSnapHeight() {
        return useSnapHeight;
    }

    /** How far down the left end looks for ground under it — Unreal's {@code LeftProjectHeight}; 0 for not at all. */
    public float leftProjectHeight() {
        return leftProjectHeight;
    }

    /** How far down the right end does — Unreal's {@code MaxFallDownLength} ("Right Project Height"). */
    public float maxFallDownLength() {
        return maxFallDownLength;
    }

    public boolean snapToCheapestArea() {
        return snapToCheapestArea;
    }

    /** The number of the area it costs as. */
    public int area() {
        return area;
    }

    /** Who takes a body across a smart link — Unreal's {@code INavLinkCustomInterface}; null for a simple one. */
    @Nullable
    public NavLinkCustom custom() {
        return custom;
    }

    /** How far above an end its cell may be looked for, blocks. */
    public float snapUp() {
        return useSnapHeight ? snapHeight : SNAP_HEIGHT;
    }

    /** How far below the left end, blocks: its window, or as far as it projects. */
    public float leftDown() {
        return Math.max(snapUp(), leftProjectHeight);
    }

    public float rightDown() {
        return Math.max(snapUp(), maxFallDownLength);
    }

    /**
     * Whether a search sees it as it sees {@code other}: the same blocks at both ends, the same ways, windows, area and
     * mover — a link moved within its blocks changes no way a search finds, and is not worth building anything again for.
     */
    public boolean sameAs(@Nullable NavLink other) {
        return other != null
                && block(leftX) == block(other.leftX)
                && block(leftY) == block(other.leftY)
                && block(leftZ) == block(other.leftZ)
                && block(rightX) == block(other.rightX)
                && block(rightY) == block(other.rightY)
                && block(rightZ) == block(other.rightZ)
                && direction == other.direction
                && snapRadius == other.snapRadius
                && snapHeight == other.snapHeight
                && useSnapHeight == other.useSnapHeight
                && leftProjectHeight == other.leftProjectHeight
                && maxFallDownLength == other.maxFallDownLength
                && snapToCheapestArea == other.snapToCheapestArea
                && area == other.area
                && custom == other.custom;
    }

    private static long block(double v) {
        return (long) Math.floor(v);
    }

    @Override
    public String toString() {
        return "NavLink[" + leftX + ", " + leftY + ", " + leftZ
                + (direction == Direction.BOTH_WAYS ? " ↔ " : direction == Direction.LEFT_TO_RIGHT ? " → " : " ← ")
                + rightX + ", " + rightY + ", " + rightZ + " "
                + NavAreas.byIndex(area) + (custom != null ? " smart" : "") + "]";
    }

    public static final class Builder {
        private final double leftX;
        private final double leftY;
        private final double leftZ;
        private final double rightX;
        private final double rightY;
        private final double rightZ;
        private Direction direction = Direction.BOTH_WAYS;
        private float snapRadius = SNAP_RADIUS;
        private float snapHeight = SNAP_HEIGHT;
        private boolean useSnapHeight;
        private float leftProjectHeight;
        private float maxFallDownLength = MAX_FALL_DOWN;
        private boolean snapToCheapestArea = true;
        private int area = NavAreas.DEFAULT.index();

        @Nullable
        private NavLinkCustom custom;

        private Builder(double leftX, double leftY, double leftZ, double rightX, double rightY, double rightZ) {
            this.leftX = leftX;
            this.leftY = leftY;
            this.leftZ = leftZ;
            this.rightX = rightX;
            this.rightY = rightY;
            this.rightZ = rightZ;
        }

        public Builder direction(Direction direction) {
            this.direction = direction == null ? Direction.BOTH_WAYS : direction;
            return this;
        }

        /** Blocks across each end looks for ground in; at least none. */
        public Builder snapRadius(float radius) {
            this.snapRadius = Float.isFinite(radius) ? Math.max(0f, radius) : SNAP_RADIUS;
            return this;
        }

        /** Blocks up and down each end looks for ground in, and that it does — Unreal's {@code bUseSnapHeight}. */
        public Builder snapHeight(float height, boolean use) {
            this.snapHeight = Float.isFinite(height) ? Math.max(0f, height) : SNAP_HEIGHT;
            this.useSnapHeight = use;
            return this;
        }

        public Builder leftProjectHeight(float height) {
            this.leftProjectHeight = Float.isFinite(height) ? Math.max(0f, height) : 0f;
            return this;
        }

        public Builder maxFallDownLength(float length) {
            this.maxFallDownLength = Float.isFinite(length) ? Math.max(0f, length) : MAX_FALL_DOWN;
            return this;
        }

        public Builder snapToCheapestArea(boolean cheapest) {
            this.snapToCheapestArea = cheapest;
            return this;
        }

        /** The area it costs as; any area, a move's too. */
        public Builder area(NavArea area) {
            this.area = area == null ? NavAreas.DEFAULT.index() : area.index();
            return this;
        }

        /** A smart link: {@code custom} takes a body across it ({@link NavLinkCustom#onLinkMoveStarted}). */
        public Builder custom(@Nullable NavLinkCustom custom) {
            this.custom = custom;
            return this;
        }

        public NavLink build() {
            return new NavLink(this);
        }
    }
}
