package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The Animation Blueprint a graph is running for</b> — Unreal's AnimInstance as {@code self} in its own graph: what an
 * Event Graph asks about the blueprint itself rather than about a component, with no Target pin
 * ({@code AnimationBlueprintTargets.blueprint}). One per entity's run, pointed at its animation instance as the run
 * starts, so a call allocates nothing.
 *
 * <p>Its members are offered in an Animation Blueprint's graph alone: nothing else runs for a blueprint.
 */
@ScriptClass(category = "es_anim", threadSafe = true)
public final class AnimationBlueprintRun {

    @Nullable
    private AnimGraphInstance instance;

    AnimationBlueprintRun() {
    }

    void bind(@Nullable AnimGraphInstance instance) {
        this.instance = instance;
    }

    /** The animation instance the run drives, or null outside a run. */
    @Nullable
    public AnimGraphInstance instance() {
        return instance;
    }

    /**
     * The mover this blueprint animates — the nearest one above it in its prefab, while it is moving a body — or
     * nothing: Unreal's {@code TryGetPawnOwner()->GetMovementComponent()}. Nothing in an editor preview, whose mover
     * moves no body and still holds the numbers it was built with; a Not Null on it (Unreal's Is Valid) is the guard
     * every update opens with. Wire it into the Target of what reads the mover — left unwired, a Target reads nothing.
     */
    @Nullable
    @ScriptCallable(pure = true, keywords = {"try get pawn owner", "movement component", "mover"})
    public MovementComponent getOwningMovement() {
        AnimGraphInstance bound = instance;
        Object source = bound == null ? null : bound.movementSource();
        return source instanceof MovementComponent mover && mover.hasBody() ? mover : null;
    }

    /**
     * What a named curve of the playing animation is at — Unreal's {@code GetCurveValue}: the value the last update
     * blended, so one update behind a graph that reads it; 0 for a curve nothing plays.
     *
     * @param curveName the curve's name, as the clip names it
     * @implNote Unreal reads the proxy's curves, filled during evaluation ({@code AnimInstance.cpp:2184-2193}), so its
     * {@code BlueprintUpdateAnimation} sees the previous frame's too. A linear walk over a handful of interned names,
     * which is what every per-frame reader of a curve does.
     */
    @ScriptCallable(pure = true)
    public float getCurveValue(String curveName) {
        AnimGraphInstance bound = instance;
        return bound == null || curveName == null || curveName.isEmpty() ? 0f : bound.curveValue(curveName);
    }
}
