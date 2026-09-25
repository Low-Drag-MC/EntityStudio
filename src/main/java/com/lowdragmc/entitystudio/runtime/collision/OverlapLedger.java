package com.lowdragmc.entitystudio.runtime.collision;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * <b>A level's overlaps, as a whole</b> — what one volume's own list cannot answer (doc 41 §6.2).
 *
 * <ul>
 *   <li><b>Entity level</b>: how many pairs are open between two entities, so the first one sends
 *       Unreal's {@code OnActorBeginOverlap} and the last one its end. Unreal asks
 *       {@code AreActorsOverlapping} by scanning both actors' components; a count is the same answer
 *       without the scan.</li>
 *   <li><b>Who is holding what</b>: the volumes with a pair open, so an entity that leaves the world —
 *       or switches its collision off — can end every pair it is part of on the spot, whether it
 *       carried the volume or was the body a volume had found.</li>
 * </ul>
 *
 * <p>⚠️ <b>Counted and announced are two facts.</b> A pair is counted the moment it opens, before
 * anybody hears of it, and the entity-level begin is announced after the volumes' own handlers ran
 * — Unreal's order. A handler in between can end the pair (a pickup that removes what touched it):
 * the end then finds the count it takes back, and nothing was announced, so nothing is ended at
 * entity level either. Counting after the handlers left that pair counted for good.
 *
 * <p>⚠️ <b>And an End waits for its Begin to be told.</b> The same pickup ends the pair while the other
 * volume, the bus and the entities have not yet heard it begin; told there and then, they would hear
 * the End first and the Begin after — a coin they are inside of for good. So an End that arrives
 * while its pair's Begin is being told is kept until the Begin has reached everybody
 * ({@link #beginTelling}). Unreal tells it on the spot and has this ordering bug; stricter, on purpose.
 *
 * <p>One per level and side, kept by the level's {@link CollisionWorld}: a volume only ever holds a
 * pair while it is in that world.
 */
public final class OverlapLedger {

    private static final int COUNT = 0;
    private static final int ANNOUNCED = 1;

    private final Set<ColliderComponent> holding = new LinkedHashSet<>();
    /**
     * Open pairs between two entities, stored under both — the same array either way round:
     * {@code [COUNT]} how many, {@code [ANNOUNCED]} 1 once the entity-level begin went out. Two volumes
     * of one entity are counted under it too (never announced), so an entity that leaves the world is
     * found here whatever it was overlapping.
     */
    private final Map<Entity, Map<Entity, int[]>> pairs = new IdentityHashMap<>();

    OverlapLedger() {
    }

    @Nullable
    static OverlapLedger of(@Nullable Level level) {
        CollisionWorld world = level == null ? null : CollisionWorld.existing(level);
        return world == null ? null : world.overlaps();
    }

    void holds(ColliderComponent volume) {
        holding.add(volume);
    }

    void released(ColliderComponent volume) {
        holding.remove(volume);
    }

    /** One more pair between the two. */
    void pairBegan(Entity a, Entity b) {
        int[] pair = pairs.computeIfAbsent(a, key -> new IdentityHashMap<>()).get(b);
        if (pair == null) {
            pair = new int[2];
            pairs.get(a).put(b, pair);
            pairs.computeIfAbsent(b, key -> new IdentityHashMap<>()).put(a, pair);
        }
        pair[COUNT]++;
    }

    /**
     * Marks the two as overlapping at entity level; true when that is news — a pair is still open
     * between them and nobody has been told. Never for an entity and itself.
     */
    boolean announce(Entity a, Entity b) {
        int[] pair = a == b ? null : pair(a, b);
        if (pair == null || pair[ANNOUNCED] != 0) {
            return false;
        }
        pair[ANNOUNCED] = 1;
        return true;
    }

    /** One pair fewer between the two; true when it was the last and the begin had been announced. */
    boolean pairEnded(Entity a, Entity b) {
        int[] pair = pair(a, b);
        if (pair == null) {
            return false;
        }
        if (--pair[COUNT] > 0) {
            return false;
        }
        forget(a, b);
        forget(b, a);
        return pair[ANNOUNCED] != 0;
    }

    @Nullable
    private int[] pair(Entity a, Entity b) {
        Map<Entity, int[]> ofA = pairs.get(a);
        return ofA == null ? null : ofA.get(b);
    }

    private void forget(Entity from, Entity to) {
        Map<Entity, int[]> of = pairs.get(from);
        if (of != null) {
            of.remove(to);
            if (of.isEmpty()) {
                pairs.remove(from);
            }
        }
    }

    /** The two ends a pair joins, either way round: two volumes, or a volume and a body. By identity. */
    record Ends(Object a, Object b) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Ends other && (other.a == a && other.b == b || other.a == b && other.b == a);
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(a) ^ System.identityHashCode(b);
        }
    }

    /** Pairs whose Begin is being told, each with the End it is to wait for. */
    private final Map<Ends, List<Runnable>> telling = new HashMap<>();

    /**
     * <b>A pair's Begin is being told</b>: should one of its listeners end the pair meanwhile — a coin
     * that is picked up, a blade switched off — the End waits until every listener has heard the Begin,
     * so nobody hears them the wrong way round.
     *
     * @return false when this pair is already being told — the outer telling owns it
     */
    boolean beginTelling(Ends ends) {
        return telling.putIfAbsent(ends, new ArrayList<>(0)) == null;
    }

    /** Whether {@code end} has to wait for the pair's Begin; if so, it is kept and told afterwards. */
    boolean holdEnd(Ends ends, Runnable end) {
        List<Runnable> waiting = telling.get(ends);
        if (waiting == null) {
            return false;
        }
        waiting.add(end);
        return true;
    }

    /** The Begin is told: now the End, if a listener brought one. */
    void doneTelling(Ends ends) {
        List<Runnable> waiting = telling.remove(ends);
        if (waiting != null) {
            waiting.forEach(Runnable::run);
        }
    }

    /** Whether the two overlap at entity level — Unreal's {@code IsOverlappingActor}. */
    boolean overlapping(Entity a, Entity b) {
        int[] pair = a == b ? null : pair(a, b);
        return pair != null && pair[ANNOUNCED] != 0;
    }

    /** The entities {@code entity} overlaps at entity level — Unreal's {@code GetOverlappingActors}. */
    List<Entity> overlapping(Entity entity) {
        Map<Entity, int[]> of = pairs.get(entity);
        if (of == null) {
            return List.of();
        }
        List<Entity> out = new ArrayList<>(of.size());
        of.forEach((other, pair) -> {
            if (other != entity && pair[ANNOUNCED] != 0) {
                out.add(other);
            }
        });
        return out;
    }

    /**
     * <b>Ends every pair {@code entity} is part of, now</b> — it left the world, or its collision was
     * switched off. Both the pairs its own volumes hold and the pairs other volumes hold with it.
     */
    public static void endEverythingWith(Entity entity) {
        OverlapLedger ledger = of(entity.level());
        // ⚠️ Every entity that leaves a level comes through here — items, arrows, experience orbs —
        // and one that is in no pair costs a lookup, not a walk over every volume holding one
        if (ledger == null || !ledger.pairs.containsKey(entity)) {
            return;
        }
        // a copy: ending a pair can release a volume, and an end handler can switch another off
        List<ColliderComponent> volumes = new ArrayList<>(ledger.holding);
        for (ColliderComponent volume : volumes) {
            volume.endContactsWith(entity);
        }
    }

    /** Ends every pair with {@code entity}'s body, on the spot — its volumes' pairs are theirs. */
    static void endBodyPairsWith(Entity entity) {
        OverlapLedger ledger = of(entity.level());
        if (ledger == null || !ledger.pairs.containsKey(entity)) {
            return;
        }
        for (ColliderComponent volume : new ArrayList<>(ledger.holding)) {
            volume.endContactsWithBody(entity);
        }
    }
}
