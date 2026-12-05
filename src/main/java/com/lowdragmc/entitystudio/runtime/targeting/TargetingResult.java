package com.lowdragmc.entitystudio.runtime.targeting;

import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * One target found — Unreal's {@code FTargetingDefaultResultData}: the hit that found it and the score the sort tasks
 * add to.
 *
 * <p>The score accumulates across sort tasks — each adds its own criterion, normalised by its largest raw value — so
 * two sorts in a row rank by the sum of both, not by the second.
 */
public final class TargetingResult {

    private final HitResult hit;
    private float score;

    public TargetingResult(HitResult hit) {
        this.hit = hit;
    }

    public HitResult hit() {
        return hit;
    }

    /**
     * The body — a vanilla part's owner, as Unreal's is the hit's actor ({@link Body#ownerOf}) — or null for a result
     * that found none: a custom task may add such a result.
     */
    @Nullable
    public Entity actor() {
        return Body.ownerOf(hit.entity());
    }

    public float score() {
        return score;
    }

    public void addScore(float amount) {
        score += amount;
    }

    @Override
    public String toString() {
        Entity actor = actor();
        return (actor == null ? "nothing" : actor.getName().getString()) + " (" + score + ")";
    }
}
