package com.lowdragmc.entitystudio.runtime.targeting;

import com.lowdragmc.entitystudio.runtime.ability.TargetData;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * One search — what Unreal keeps in its data stores under an {@code FTargetingRequestHandle}: the preset, the source,
 * the results, and for an async search where it has got to.
 *
 * <p>An object rather than a handle into global stores, so there is nothing to release: Unreal's
 * {@code ReleaseTargetingRequestHandle} exists to free those stores, and forgetting it leaks. A request here is
 * garbage once nobody holds it. What stays Unreal's is the order results come in and every rule about them.
 */
public final class TargetingRequest {

    private final int handle;

    @Nullable
    private final TargetingPreset preset;

    private final TargetingSourceContext context;
    private final List<TargetingResult> results = new ArrayList<>();
    private final List<Entity> ignoredActors = new ArrayList<>(0);

    @Nullable
    private final Consumer<TargetingRequest> onComplete;

    boolean async;
    int taskIndex;
    boolean complete;
    boolean requeueOnCompletion;
    boolean removed;

    TargetingRequest(
            int handle,
            @Nullable TargetingPreset preset,
            TargetingSourceContext context,
            @Nullable Consumer<TargetingRequest> onComplete) {
        this.handle = handle;
        this.preset = preset;
        this.context = context;
        this.onComplete = onComplete;
    }

    /** Unreal's {@code FTargetingRequestHandle.Handle}: unique for the server's life, never reused. */
    public int handle() {
        return handle;
    }

    @Nullable
    public TargetingPreset preset() {
        return preset;
    }

    public TargetingSourceContext context() {
        return context;
    }

    /** Whether every task has run — Unreal's {@code bComplete}. */
    public boolean isComplete() {
        return complete;
    }

    public boolean isAsync() {
        return async;
    }

    /**
     * Search again whenever this one completes, with the same source — Unreal's
     * {@code bRequeueOnCompletion}: continuous targeting, the callback firing every round. The results are
     * emptied before each round.
     */
    public TargetingRequest requeueOnCompletion(boolean requeue) {
        this.requeueOnCompletion = requeue;
        return this;
    }

    // ---- results: what the tasks read and write ----

    /** The live results, in their order — what a task edits. */
    public List<TargetingResult> results() {
        return results;
    }

    /** Whether {@code actor} is among the results already — what every built-in task dedupes on. */
    public boolean contains(@Nullable Entity actor) {
        if (actor == null) {
            return false;
        }
        for (TargetingResult result : results) {
            if (result.actor() == actor) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adds a hit on a body not found yet — Unreal's selection tasks all do this, the first find winning.
     *
     * @return false for a hit on no body or on a body already found
     */
    public boolean add(HitResult hit) {
        Entity actor = Body.ownerOf(hit.entity());
        if (actor == null || contains(actor)) {
            return false;
        }
        results.add(new TargetingResult(hit));
        return true;
    }

    /**
     * Bodies this search's AOE queries leave out — Unreal's {@code FCollisionQueryTaskData.IgnoredActors}, set by
     * {@code OverrideCollisionQueryTaskData}, which only the AOE task reads (as in Unreal; a trace still finds them).
     */
    public List<Entity> ignoredActors() {
        return ignoredActors;
    }

    public TargetingRequest ignore(List<Entity> actors) {
        for (Entity actor : actors) {
            if (actor != null && !ignoredActors.contains(actor)) {
                ignoredActors.add(actor);
            }
        }
        return this;
    }

    // ---- reading the answer ----

    /**
     * Unreal's {@code GetTargetingResultsActors}: every result's body in order, the ones with none left out.
     * Repeats are possible only from a custom task, as in Unreal.
     */
    public List<Entity> actors() {
        List<Entity> actors = new ArrayList<>(results.size());
        for (TargetingResult result : results) {
            if (result.actor() != null) {
                actors.add(result.actor());
            }
        }
        return actors;
    }

    /** Unreal's {@code GetTargetingResults}: every result's hit in order. */
    public List<HitResult> hitResults() {
        List<HitResult> hits = new ArrayList<>(results.size());
        for (TargetingResult result : results) {
            hits.add(result.hit());
        }
        return hits;
    }

    /**
     * The results as target data — one {@code SingleTargetHit} per result, in order, ready for
     * {@code Apply Gameplay Effect To Target}.
     *
     * <p>Ours: Unreal's plugin has no conversion at all (nothing in it names a target data handle), so an ability has to
     * build one by hand from the actors.
     */
    public TargetDataHandle toTargetData() {
        List<TargetData> entries = new ArrayList<>(results.size());
        for (TargetingResult result : results) {
            entries.add(new TargetData.SingleTargetHit(result.hit()));
        }
        return TargetDataHandle.of(entries);
    }

    void completed() {
        complete = true;
        if (onComplete != null) {
            onComplete.accept(this);
        }
    }

    @Override
    public String toString() {
        return "TargetingRequest[" + handle + (complete ? " complete " : " ") + results + "]";
    }
}
