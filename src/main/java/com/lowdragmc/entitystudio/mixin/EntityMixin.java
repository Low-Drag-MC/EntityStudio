package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Makes every entity an {@link IESEntity}, and gives every entity the proxy-smoothing path.
 *
 * <p>The interface is all defaults reading a data attachment, so this adds no field and no state to
 * {@code Entity} — an entity carrying nothing pays one map lookup on tick and nothing else. That is
 * the reason it can be applied this broadly: the alternative, a base class or a marker interface
 * mods opt into, would mean vanilla mobs could never wear EntityStudio content, and "attach a pair
 * of wings to a pig" is the case this whole layer exists for.
 *
 * <p><b>Why a mixin at all.</b> There is no other way to make a class you do not own implement an
 * interface, and no other way to intercept {@code lerpTo} on one.
 *
 * <p>Ticking is <b>not</b> done here. An earlier version injected into {@code Entity.tick}, which
 * looked equivalent and is not: eight vanilla families ({@code Display}, {@code Interaction},
 * {@code Marker}, {@code EndCrystal}, {@code BlockAttachedEntity} and so item frames and paintings,
 * {@code FallingBlockEntity}, {@code PrimedTnt}, {@code AbstractMinecart}) override {@code tick()}
 * and never call {@code super}, so mounting on any of them was accepted, replicated, and then
 * silently did nothing forever. {@code EntityTickEvent.Post} fires at the call site in
 * {@code tickNonPassenger} instead, which reaches all of them — see {@code ESEntityTicker}.
 *
 * <h2>⚠️ The replicated position has to reach the mover, on any entity</h2>
 *
 * <p>This used to be an {@code @Override} on {@code StudioEntity} and nowhere else — which was
 * correct while our own entity class was the only thing that could carry a mover, and became a
 * <b>silent, severe bug</b> the moment a prefab could be mounted on anything. Since a mover is now
 * just a component on a prefab, a <i>player</i> wearing a character is the ordinary case, and on
 * every watching client that player's mover was never told where the server said it was.
 *
 * <p>What that costs is not a little jitter. {@code MovementComponent.drift} carries a proxy forward
 * between packets and refuses to keep guessing once nothing has confirmed the position for a while;
 * with {@code notePositionReplicated} never called, it refused permanently, and
 * {@code SimulatedBackend} then did exactly what it says it does — zeroed the velocity and the
 * entity's {@code deltaMovement}. So every third party saw a mover reporting <b>0 b/s</b> for a body
 * visibly running past them, an Animation Blueprint blending an idle over it, and nothing logged.
 *
 * <p>It was invisible in single player for a structural reason: the only copy that is a proxy there
 * is the integrated server's client-side twin of an entity <i>it is itself moving</i>. It took a
 * second real client to see it.
 */
@Mixin(Entity.class)
public abstract class EntityMixin implements IESEntity {

    /**
     * Hands a replicated position to whatever mover is driving this entity, which owns the
     * smoothing, and takes vanilla out of the loop while it does.
     *
     * <p>Cancelled rather than followed, because the mover decides — and <b>refusing is one of its
     * answers</b>: an autonomous copy has already simulated past what this packet describes.
     * Letting vanilla's {@code lerpTo} also run would arm a smoothing target that drags the body
     * back toward a round-trip-old position every tick.
     *
     * <p>Falls through to vanilla when there is no mover, which is every entity in the world bar a
     * handful.
     */
    @Inject(method = "lerpTo", at = @At("HEAD"), cancellable = true)
    private void entitystudio$moverTakesTheReplicatedPosition(
            double x, double y, double z, float yRot, float xRot, int steps, CallbackInfo callback) {
        Entity self = (Entity) (Object) this;
        MovementComponent mover = ESEntityInstances.drivingMover(self);
        if (mover != null) {
            mover.absorbReplicatedPosition(self, x, y, z, yRot, steps);
            callback.cancel();
        }
    }
}
