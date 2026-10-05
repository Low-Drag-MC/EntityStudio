package com.lowdragmc.entitystudio.core.navigation;

/**
 * <b>A kind of ground, or of move</b> — Unreal's {@code UNavArea} (doc 50 §4.5, §5.10): what crossing it costs by
 * default, what stepping into it costs once, its flags, and what a body has to be able to do to go there at all.
 * Registered with {@link NavAreas}, which numbers it; a cell holds the number of its ground.
 *
 * <p>Ground areas are what a cell is: chosen by {@link #priority} where several apply — what is in the body's space
 * or under its feet, the water it stands in, what is next to it; a block is given one by the block tag
 * {@code <namespace>:nav_area/<path>} ({@code NavBlockTable.tagOf}). The rest ({@link #isMove}) are what a step is — a
 * jump, a climb, a door opened, costing on top of the ground's — or the two situations a body is in, a doorway and the
 * bottom of deep water, paid for instead of its ground unless the ground is dearer, and entered at their own entering
 * cost ({@code NavPathfinder#situations}).
 *
 * <p>Unreal's rules, as they carry over: a default cost of {@link Float#POSITIVE_INFINITY} keeps everyone off unless a
 * filter gives it a cost; flags of 0 keep everyone off whatever a filter says (Unreal's {@code AreaFlags == 0}); a
 * filter's include and exclude flags are tested against {@link #flags}. Not Unreal's: {@link #requires} — a body
 * without those capabilities never goes there, whatever the filter (its navigation data per kind of agent, in a world
 * with one graph for all of them) — and {@link #priority}, which a voxel cell needs and a navmesh polygon does not.
 */
public final class NavArea {

    /** The flag every built-in area has: Unreal's default {@code AreaFlags} of 1. */
    public static final int WALKABLE = 1;

    private final String id;
    private final int index;
    private final float defaultCost;
    private final float enteringCost;
    private final int flags;
    private final int requires;
    private final int priority;
    private final int color;
    private final boolean move;

    private NavArea(Builder builder, int index) {
        this.id = builder.id;
        this.index = index;
        this.defaultCost = builder.cost;
        this.enteringCost = builder.entering;
        this.flags = builder.flags;
        this.requires = builder.requires;
        this.priority = builder.priority;
        this.color = builder.color;
        this.move = builder.move;
    }

    /** An area to hand to {@link NavAreas#register}. */
    public static Builder builder(String id) {
        return new Builder(id);
    }

    /** The registry id, {@code namespace:path} — {@code entitystudio:water}. */
    public String id() {
        return id;
    }

    /** Its number, what a cell holds: fixed for the built-in ones, in registration order after them. */
    public int index() {
        return index;
    }

    /**
     * What crossing it costs, as a multiple of the time it takes — Unreal's {@code DefaultCost}; what a filter does not
     * override. {@link Float#POSITIVE_INFINITY}: nobody, unless a filter gives it a cost.
     */
    public float defaultCost() {
        return defaultCost;
    }

    /** What stepping into it from other ground costs once, in ticks — Unreal's {@code FixedAreaEnteringCost}. */
    public float enteringCost() {
        return enteringCost;
    }

    /** Unreal's {@code AreaFlags}: what a filter's include and exclude flags test; 0 keeps everyone off. */
    public int flags() {
        return flags;
    }

    /** The capability bits a body needs to go there ({@link NavCapabilities}); 0 for none. */
    public int requires() {
        return requires;
    }

    /** Which area a cell is when several apply: the highest. */
    public int priority() {
        return priority;
    }

    /** What the navigation view draws it in, RGB — Unreal's {@code DrawColor}. */
    public int color() {
        return color;
    }

    /**
     * Whether it is not ground a block gives: a kind of move, costing on top of the ground's, or a situation a body is
     * in — a doorway, the bottom of deep water. Not given by a block tag, and not what the search's estimate assumes.
     */
    public boolean isMove() {
        return move;
    }

    @Override
    public String toString() {
        return id;
    }

    public static final class Builder {
        private final String id;
        private float cost = 1f;
        private float entering;
        private int flags = WALKABLE;
        private int requires;
        private int priority;
        private int color = 0xFF00FF;
        private boolean move;

        private Builder(String id) {
            this.id = id;
        }

        /** Its default cost: at least 0; {@link Float#POSITIVE_INFINITY} keeps everyone off unless a filter says. */
        public Builder cost(float cost) {
            this.cost = Float.isNaN(cost) ? Float.POSITIVE_INFINITY : Math.max(0f, cost);
            return this;
        }

        /**
         * What stepping into it costs once, ticks, at least 0; {@link Float#POSITIVE_INFINITY} (or NaN) keeps everyone
         * out unless a filter says otherwise, as Unreal's {@code DT_UNWALKABLE_POLY_COST} entering cost does.
         */
        public Builder entering(float ticks) {
            this.entering = Float.isNaN(ticks) ? Float.POSITIVE_INFINITY : Math.max(0f, ticks);
            return this;
        }

        public Builder flags(int flags) {
            this.flags = flags;
            return this;
        }

        /** What a body has to be able to do to go there. */
        public Builder requires(NavCapability... capabilities) {
            this.requires = NavCapabilities.bits(capabilities);
            return this;
        }

        public Builder priority(int priority) {
            this.priority = priority;
            return this;
        }

        public Builder color(int rgb) {
            this.color = rgb & 0xFFFFFF;
            return this;
        }

        /** A kind of move, costing on top of the ground's. */
        public Builder move() {
            this.move = true;
            return this;
        }

        NavArea build(int index) {
            return new NavArea(this, index);
        }

        String id() {
            return id;
        }
    }
}
