package com.lowdragmc.entitystudio.core.navigation;

import java.util.Arrays;

/**
 * What a search pays for each kind of ground and each kind of move — Unreal's {@code UNavigationQueryFilter} and its
 * {@code FNavigationQueryFilter} (doc 50 §4.5, §5.10). Immutable; {@link #toBuilder} to change one.
 *
 * <p>Per {@link NavArea}, as Unreal's {@code Areas} entries: excluded, or its cost and entering cost overridden; what
 * is not overridden is the area's own default. Unreal's include and exclude flags are tested against each area's
 * {@link NavArea#flags}: an area passes when it has an included flag and no excluded one. "This body does not jump
 * here" is {@code exclude(NavAreas.JUMP)}, the way Unreal says it — its pathfinding never reads {@code bCanJump}. What
 * a body cannot do at all is not a filter's to say: that is {@link NavArea#requires}, checked whatever the filter.
 *
 * <p>Not Unreal's: an overridden cost may be under 1 — Unreal clamps an override to 1 while letting an area's own
 * default go under it — and the estimate allows for the cheapest ground, as Unreal's {@code lowestAreaCost} does,
 * except that it may be above 1 (Unreal's starts at 1) and a 0 stays 0 (Unreal's estimate then takes 1, and can
 * overestimate). Like Unreal's runtime filter ({@code FRecastQueryFilter}), the last call for an area wins: a cost
 * given after an exclusion lets the area in again.
 */
public final class NavQueryFilter {

    private static final NavQueryFilter DEFAULTS =
            new NavQueryFilter(noOverrides(), noOverrides(), 0L, -1, 0, 4096, 1f);

    /** Per area number: an overriding cost, or NaN for the area's own. */
    private final float[] cost;
    /** Per area number: an overriding entering cost, or NaN for the area's own. */
    private final float[] entering;
    /** Bit per area number: excluded. */
    private final long excluded;

    private final int includeFlags;
    private final int excludeFlags;
    private final int maxSearchNodes;
    private final float heuristicScale;
    private final boolean walksAsDefault;

    private NavQueryFilter(
            float[] cost,
            float[] entering,
            long excluded,
            int includeFlags,
            int excludeFlags,
            int maxSearchNodes,
            float heuristicScale) {
        this.cost = cost;
        this.entering = entering;
        this.excluded = excluded;
        this.includeFlags = includeFlags;
        this.excludeFlags = excludeFlags;
        this.maxSearchNodes = maxSearchNodes;
        this.heuristicScale = heuristicScale;
        this.walksAsDefault =
                excluded == 0L && includeFlags == -1 && excludeFlags == 0 && allNaN(cost) && allNaN(entering);
    }

    private static float[] noOverrides() {
        float[] none = new float[NavAreas.MAX];
        Arrays.fill(none, Float.NaN);
        return none;
    }

    private static boolean allNaN(float[] overrides) {
        for (float override : overrides) {
            if (!Float.isNaN(override)) {
                return false;
            }
        }
        return true;
    }

    /** Every area at its own costs, every flag included: Unreal's {@code DefaultQueryFilter}. */
    public static NavQueryFilter defaults() {
        return DEFAULTS;
    }

    /**
     * What crossing area number {@code area} costs, as a multiple of the time; negative when nobody goes there by this
     * filter — excluded, its flags not passing, or a cost or an entering cost of {@link Float#POSITIVE_INFINITY}
     * (Unreal's {@code passFilter} keeps out of an area either of whose costs is {@code DT_UNWALKABLE_POLY_COST}).
     */
    public float cost(int area) {
        NavArea of = NavAreas.byIndex(area);
        if ((excluded >>> area & 1L) != 0 || !passes(of) || Float.isInfinite(entering(area))) {
            return -1f;
        }
        float overridden = cost[area];
        float own = Float.isNaN(overridden) ? of.defaultCost() : overridden;
        return Float.isInfinite(own) ? -1f : own;
    }

    public float cost(NavArea area) {
        return cost(area.index());
    }

    /**
     * What area number {@code area} costs {@code agent} by this filter: negative where it never goes — it cannot do
     * what the area needs ({@link NavArea#requires}), whatever this filter says, or this filter keeps it off.
     */
    public float costFor(NavAgent agent, int area) {
        return agent.canAll(NavAreas.byIndex(area).requires()) ? cost(area) : -1f;
    }

    /** Whether {@code agent} goes onto {@code area} at all by this filter. */
    public boolean allows(NavAgent agent, NavArea area) {
        return costFor(agent, area.index()) >= 0f;
    }

    public boolean excludes(int area) {
        return cost(area) < 0f;
    }

    public boolean excludes(NavArea area) {
        return excludes(area.index());
    }

    /** What stepping into area number {@code area} from another costs once, in ticks. */
    public float entering(int area) {
        float overridden = entering[area];
        return Float.isNaN(overridden) ? NavAreas.byIndex(area).enteringCost() : overridden;
    }

    public float entering(NavArea area) {
        return entering(area.index());
    }

    /** Whether {@code area}'s flags pass this filter's: one included, none excluded — Unreal's {@code passFilter}. */
    public boolean passes(NavArea area) {
        return (area.flags() & includeFlags) != 0 && (area.flags() & excludeFlags) == 0;
    }

    /** Unreal's {@code IncludeFlags}: every bit, by default. */
    public int includeFlags() {
        return includeFlags;
    }

    /** Unreal's {@code ExcludeFlags}: none, by default. */
    public int excludeFlags() {
        return excludeFlags;
    }

    /** At most this many nodes are expanded before the search settles for the closest it got. */
    public int maxSearchNodes() {
        return maxSearchNodes;
    }

    /** The estimate's weight: 1 is optimal, above it faster and up to that much longer. */
    public float heuristicScale() {
        return heuristicScale;
    }

    /**
     * Whether this filter goes everywhere the default one does, at the same costs: they differ at most in how long they
     * search and how they estimate, which what is joined where (a coarse level's groups) does not depend on.
     */
    public boolean walksAsDefault() {
        return walksAsDefault;
    }

    /** The cheapest ground can be by this filter: what the estimate may assume every block costs. */
    float cheapestGround() {
        float cheapest = Float.MAX_VALUE;
        for (NavArea area : NavAreas.all()) {
            if (!area.isMove()) {
                float c = cost(area.index());
                if (c >= 0f) {
                    cheapest = Math.min(cheapest, c);
                }
            }
        }
        return cheapest == Float.MAX_VALUE ? 1f : cheapest;
    }

    public Builder toBuilder() {
        return new Builder(
                cost.clone(), entering.clone(), excluded, includeFlags, excludeFlags, maxSearchNodes, heuristicScale);
    }

    public static final class Builder {
        private final float[] cost;
        private final float[] entering;
        private long excluded;
        private int includeFlags;
        private int excludeFlags;
        private int maxSearchNodes;
        private float heuristicScale;

        private Builder(
                float[] cost,
                float[] entering,
                long excluded,
                int includeFlags,
                int excludeFlags,
                int maxSearchNodes,
                float heuristicScale) {
            this.cost = cost;
            this.entering = entering;
            this.excluded = excluded;
            this.includeFlags = includeFlags;
            this.excludeFlags = excludeFlags;
            this.maxSearchNodes = maxSearchNodes;
            this.heuristicScale = heuristicScale;
        }

        /** {@code area} costs {@code multiplier} times the time — at least 0 — and is no longer excluded. */
        public Builder cost(NavArea area, float multiplier) {
            cost[area.index()] = Float.isNaN(multiplier) ? Float.NaN : Math.max(0f, multiplier);
            excluded &= ~(1L << area.index());
            return this;
        }

        /** Nobody goes onto {@code area} by this filter — Unreal's {@code bIsExcluded}. */
        public Builder exclude(NavArea area) {
            excluded |= 1L << area.index();
            return this;
        }

        /**
         * Stepping into {@code area} costs {@code ticks} once, at least 0; {@link Float#POSITIVE_INFINITY} keeps
         * everyone out of it, as an infinite cost does. NaN takes the override away.
         */
        public Builder entering(NavArea area, float ticks) {
            entering[area.index()] = Float.isNaN(ticks) ? Float.NaN : Math.max(0f, ticks);
            return this;
        }

        public Builder includeFlags(int flags) {
            this.includeFlags = flags;
            return this;
        }

        public Builder excludeFlags(int flags) {
            this.excludeFlags = flags;
            return this;
        }

        public Builder maxSearchNodes(int nodes) {
            this.maxSearchNodes = Math.max(1, nodes);
            return this;
        }

        public Builder heuristicScale(float scale) {
            this.heuristicScale = Math.max(0f, scale);
            return this;
        }

        public NavQueryFilter build() {
            return new NavQueryFilter(
                    cost.clone(),
                    entering.clone(),
                    excluded,
                    includeFlags,
                    excludeFlags,
                    maxSearchNodes,
                    heuristicScale);
        }
    }
}
