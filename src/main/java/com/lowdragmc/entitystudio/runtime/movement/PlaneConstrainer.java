package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>Keeps a constrained body on its plane</b> — Unreal's {@code ConstrainLocationToPlane} /
 * {@code SnapUpdatedComponentToPlane}, at the one place that knows where the body is.
 *
 * <h2>⚠️ Why this is not in the solver with the other half</h2>
 *
 * <p>{@code MoveSolver} takes the off-plane component out of the proposed <i>movement</i>, which is
 * all it can do: neither {@code MoveState} nor {@code MoveEnv} carries a position, deliberately —
 * the solver computes steps and the executor owns where the body ends up. So "you have drifted
 * 0.3 blocks off, come back" is a sentence the solver cannot form.
 *
 * <p>And it has to be said by somebody, because <b>the solver is not the only thing that moves the
 * body</b>. Vanilla's own collision resolution slides a body along a wall, a boat or another entity
 * shoves it, a piston pushes it, an instant effect teleports it; none of that goes through a
 * proposal. A constraint that only cleaned the proposal would hold for a minute and then quietly
 * stop being true. Whatever moved the body, the next sweep pulls it back.
 *
 * <h2>⭐ Folded into the step, not applied as a teleport</h2>
 *
 * <p>The correction is added to the displacement the sweep was about to make, so it goes through
 * vanilla's collision like everything else. A body a long way off its plane is pulled back as far
 * as the world allows and is stopped by whatever is between — rather than being teleported into a
 * wall, which is what snapping the position directly would do.
 */
public final class PlaneConstrainer implements MoveExecutor {

    @Nullable
    private MoveExecutor delegate;
    @Nullable
    private Entity body;
    private boolean enabled;

    private final Vector3f normal = new Vector3f();
    private double offset;
    private final Vector3f adjusted = new Vector3f();

    /**
     * Arms the wrapper for one tick.
     *
     * @param settings <b>this tick's derived settings</b>, not the authored ones — a modifier is
     *                 how a script switches a plane on for a while, so reading the author's copy
     *                 would ignore exactly the case the feature is reachable through
     */
    public MoveExecutor begin(MoveExecutor delegate, @Nullable Entity body, MoveSettings settings) {
        this.delegate = delegate;
        this.body = body;
        this.enabled = settings.planarConstraint;
        normal.set(settings.planarConstraintNormal);
        offset = settings.planarConstraintOffset;
        return this;
    }

    @Override
    public void sweep(Vector3f delta, SweepResult out) {
        if (delegate == null) {
            out.reset();
            return;
        }
        if (!enabled || body == null || normal.lengthSquared() < 1e-8f) {
            delegate.sweep(delta, out);
            return;
        }
        // ⚠️ The delta is NOT projected here — the solver already did that, and doing it twice
        // would be a second copy of a rule that can then disagree with the first. What this adds is
        // only the correction, which is the part the solver cannot compute.
        adjusted.set(delta);
        float off = MovementUtils.offPlane(body.getX(), body.getY(), body.getZ(), normal, offset);
        adjusted.x -= normal.x * off;
        adjusted.y -= normal.y * off;
        adjusted.z -= normal.z * off;
        delegate.sweep(adjusted, out);
    }
}
