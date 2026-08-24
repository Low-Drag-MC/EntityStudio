package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.ESKnockback;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.FlyingAnimal;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Turns off vanilla's velocity integrator for a body an EntityStudio mover is driving.
 *
 * <p>{@code LivingEntity.travel} is the whole of vanilla's movement: gravity, drag, water and lava
 * physics, elytra, the walk speed attribute, and the {@code move(MoverType.SELF, …)} that applies
 * the result. Our solver produces the same kind of answer and applies it through the same
 * {@code move}, so with both running the body is integrated twice.
 *
 * <p><b>Cancelling both sides is required, not symmetric politeness.</b> On the client the local
 * player runs {@code travel} from {@code aiStep}. On the server it is less obvious:
 * {@code ServerPlayer.tick()} does <i>not</i> call {@code super.tick()} — the {@code LivingEntity}
 * chain runs from {@code doTick()}, which the connection tick calls, after the level tick where our
 * mover ran. So the server would simulate the player with our solver, then integrate it again with
 * vanilla's, and the second one would be what {@code ServerEntity} broadcasts as the velocity.
 *
 * <p><b>{@code calculateEntityAnimation} is kept.</b> It sits at the tail of {@code travel},
 * <i>outside</i> the {@code isControlledByLocalInstance()} block, and it is what drives
 * {@code walkAnimation} — the limb swing every vanilla renderer reads. Cancelling the method
 * wholesale froze the arms and legs of a body that was plainly running, and only for mounts that do
 * not replace the vanilla model, so it would have been found late and blamed on the animation
 * system.
 *
 * <h2>What this gives up</h2>
 *
 * <p>Everything else in {@code travel}, for driven bodies only — and this list used to be long.
 * <b>Elytra flight, creative flight, ladders, levitation, slow-falling, dolphin's grace, the
 * water-movement-efficiency attribute and the movement-speed attribute have all been reimplemented</b>
 * as modes and {@code MoveEnv} facts (README §6.8), so what is left is the block-slipperiness curve
 * (which {@code WalkingMode} models as a grip term rather than transcribing) and anything that
 * writes {@code deltaMovement} from the side.
 *
 * <p>⚠️ <b>That last one is not nothing.</b> A driven body overwrites {@code deltaMovement} from its
 * own velocity every tick, so an outside push is lost unless something converts it into a layered
 * move — which is what {@code ESKnockback} does for knockback and what nothing yet does for
 * <b>firework rockets</b>, flowing water, bubble columns or entity shoving. Said out loud because
 * "rockets stopped working" is otherwise a bug report with no obvious cause.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {

    @Shadow
    public abstract void calculateEntityAnimation(boolean includeHeight);

    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void entitystudio$suppressVanillaIntegrator(Vec3 travelVector, CallbackInfo callback) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!DrivenEntities.isDriven(self)) {
            return;
        }
        calculateEntityAnimation(self instanceof FlyingAnimal);
        callback.cancel();
    }

    /**
     * <b>A driven body's facing is its mover's, whatever vanilla just decided.</b>
     *
     * <p>{@code LivingEntity.tick()} ends by working out a body angle from the direction the entity
     * has travelled since last tick and easing {@code yBodyRot} toward it
     * ({@code tickHeadTurn}, 21.1 lines 2496–2525). That rule and ours are answering the same
     * question, and while they usually agree — a body walking forwards faces forwards — they
     * disagree by exactly the interesting amount: a strafing character, a body held to the camera, a
     * turn that has not finished. Two writers, no exception, and the loser is whoever ran first.
     *
     * <p><b>Which is why this is a re-assert and not a cancel.</b> On both clients and for every
     * mob on the server, our mover already runs after this method returns — {@code EntityTickEvent}
     * fires at the call site in {@code tickNonPassenger} — so we win by ordering and this injection
     * is a no-op that writes the value that is already there. The case it exists for is the
     * <b>server's player</b>: {@code ServerPlayer.tick()} does not call {@code super.tick()}; the
     * {@code LivingEntity} chain runs from {@code doTick()}, which the connection tick calls
     * <i>after</i> the level tick our mover ran in. So on the server, and only there, vanilla ran
     * second and the server's own record of which way a player's body pointed was vanilla's guess —
     * while every client had the mover's answer. That is a disagreement about a replicated value,
     * discovered by reading rather than by a symptom, because nothing on the server reads
     * {@code yBodyRot} today.
     *
     * <p>Cancelling {@code tickHeadTurn} instead would also work and costs more: it is
     * {@code protected} and {@code Mob} overrides it (its {@code BodyRotationControl} is where a
     * mob's body angle comes from), so it would take two injections to cover what one re-assert
     * covers, and it would drop the {@code animStep} negation that makes a vanilla model's legs
     * swing backwards when it walks backwards.
     */
    /**
     * The replicated position goes to the mover, on a <b>living</b> entity too.
     *
     * <p>{@code EntityMixin} carries the same injection and it is not enough on its own:
     * {@code LivingEntity.lerpTo} overrides {@code Entity.lerpTo} and does <b>not</b> call
     * {@code super}, so an injection on the base class never runs for a mob or a player — which is
     * every entity anybody actually wears a character prefab on. It is the identical trap
     * {@code EntityMixin}'s own javadoc records for {@code Entity.tick}, met a second time.
     *
     * <p>What it costs when it is missing is on {@code EntityMixin}: the proxy is never told where
     * the server says it is, {@code drift} stops guessing, {@code SimulatedBackend} zeroes the
     * velocity, and every third party watches an idle animation slide past at walking speed.
     */
    /**
     * <b>Knockback goes to the mover, or it goes nowhere.</b>
     *
     * <p>Vanilla's {@code knockback} assigns {@code deltaMovement}; a driven body overwrites that
     * from its own velocity every tick, so before this the shove was simply lost — an ordinary pig
     * moved 6.61 blocks and a mover-driven one moved 0.00 under the identical call.
     *
     * <p>At TAIL rather than HEAD, and <b>not</b> cancelling: everything vanilla does before the
     * assignment is worth keeping — the NeoForge {@code LivingKnockBackEvent}, the knockback
     * resistance attribute, {@code hasImpulse}. What is not worth keeping is the assignment, and it
     * costs nothing to let it happen and then supersede it, because the mover overwrites
     * {@code deltaMovement} on its next tick anyway. Injecting at HEAD instead would mean
     * transcribing the event and the attribute here, which is two more things to get out of step.
     *
     * <p>⚠️ <b>The values read here are vanilla's adjusted ones, and that is deliberate but subtle.</b>
     * {@code knockback} assigns the event's results and the resistance multiplier back into its own
     * <i>parameters</i> ({@code strength = event.getStrength()}, and so on), so at TAIL the slots
     * hold the post-event, post-resistance numbers rather than what the caller passed. Re-running the
     * event here instead would fire it twice, and transcribing the resistance would be a second copy
     * of a formula to keep in step.
     *
     * <p>⚠️ <b>TAIL, not RETURN.</b> A cancelled event returns early, and that is a different return
     * instruction — {@code TAIL} injects only before the last one, so a cancelled knockback never
     * reaches us. {@code RETURN} would catch both and quietly resurrect hits that a mod had
     * cancelled.
     */
    @Inject(method = "knockback", at = @At("TAIL"))
    private void entitystudio$knockbackReachesTheMover(double strength, double x, double z,
                                                       CallbackInfo callback) {
        LivingEntity self = (LivingEntity) (Object) this;
        MovementComponent mover = DrivenEntities.drivingMover(self);
        if (mover != null) {
            ESKnockback.apply(self, mover, strength, x, z);
        }
    }

    @Inject(method = "lerpTo", at = @At("HEAD"), cancellable = true)
    private void entitystudio$moverTakesTheReplicatedPosition(
            double x, double y, double z, float yRot, float xRot, int steps, CallbackInfo callback) {
        LivingEntity self = (LivingEntity) (Object) this;
        var mover = com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances.drivingMover(self);
        if (mover != null) {
            // the mover decides, and refusing is one of its answers - vanilla gets no say either way
            mover.absorbReplicatedPosition(self, x, y, z, yRot, steps);
            callback.cancel();
        }
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void entitystudio$moverOwnsTheBodyAngle(CallbackInfo callback) {
        LivingEntity self = (LivingEntity) (Object) this;
        MovementView mover = DrivenEntities.drivingMover(self);
        if (mover != null) {
            self.yBodyRot = mover.yaw();
        }
    }
}
