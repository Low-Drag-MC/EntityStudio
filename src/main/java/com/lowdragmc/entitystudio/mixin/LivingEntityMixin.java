package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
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
 * <p><b>{@code calculateEntityAnimation} is the mover's</b> — it drives {@code walkAnimation}, the
 * limb swing every vanilla renderer reads, and it measures the stride as how far the entity has come
 * since the level last took its old position. ⚠️⚠️ That was "kept" here once, called from this
 * hook, and it never worked: the mover moves the body <i>after</i> the entity's own tick
 * ({@code EntityTickEvent.Post}), so at this point of every tick the entity has not moved yet and
 * the stride read 0 — every driven body drawn with vanilla's model walked with its legs still.
 * Measured: a driven pig walking a block and a half had a limb swing of 0.0. The mover now strides
 * the limbs itself once it has moved the body ({@code MovementComponent.strideVanillaLimbs}), and
 * vanilla's own calls — from {@code travel}, {@code RemotePlayer.tick} and the rest — are
 * {@link #entitystudio$strideIsTheMovers the mover's to skip}.
 *
 * <h2>What this gives up</h2>
 *
 * <p>Everything else in {@code travel}, for driven bodies only — and this list used to be long.
 * <b>Elytra flight, creative flight, ladders, levitation, slow-falling, dolphin's grace, the
 * water-movement-efficiency attribute and the movement-speed attribute have all been reimplemented</b>
 * as modes and {@code MoveEnv} facts (README §6.8), so what is left is the block-slipperiness curve
 * (which {@code WalkingMode} models as a grip term rather than transcribing) and anything that
 * writes {@code deltaMovement} from the side — and that last one is no longer a gap either: such a
 * write becomes a layered move ({@code MovementComponent.absorbWorldPush} for what the body's own
 * move meets — bubble columns, slime — and {@code absorbExternalPush} for everything written between
 * ticks), so knockback, fireworks, explosions, currents and one entity shoving another all reach a
 * driven body again, put on the steering client's frames by the server (doc 54 §9). It is why this
 * class no longer carries a knockback injection.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {

    /**
     * The sound a struck body makes, as loud as its {@link com.lowdragmc.entitystudio.core.ability.VanillaRule#HURT_SOUND}
     * says — Minecraft plays it on each client as the damage event arrives, whatever struck it.
     */
    @org.spongepowered.asm.mixin.injection.ModifyArg(
            method = "handleDamageEvent",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/LivingEntity;playSound(Lnet/minecraft/sounds/SoundEvent;FF)V"),
            index = 1)
    private float entitystudio$hurtSoundAsTheBodySays(float volume) {
        return volume
                * com.lowdragmc.entitystudio.runtime.ability.VanillaDamageBridge.factor(
                        (LivingEntity) (Object) this, com.lowdragmc.entitystudio.core.ability.VanillaRule.HURT_SOUND);
    }

    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void entitystudio$suppressVanillaIntegrator(Vec3 travelVector, CallbackInfo callback) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!DrivenEntities.isDriven(self)) {
            return;
        }
        callback.cancel();
    }

    /**
     * <b>Line of sight is from eyes to eyes</b> (doc 43). Vanilla takes each body's feet and its eyes'
     * height above them the world's way up, which for a body on a ceiling is inside the ceiling: it
     * saw nothing and nothing saw it. Either body turned, both are asked where their eyes are.
     */
    @Inject(method = "hasLineOfSight", at = @At("HEAD"), cancellable = true)
    private void entitystudio$eyesToEyes(
            net.minecraft.world.entity.Entity other,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> callback) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (com.lowdragmc.entitystudio.runtime.entity.IESEntity.of(self).esTurnedUp() == null
                && com.lowdragmc.entitystudio.runtime.entity.IESEntity.of(other).esTurnedUp() == null) {
            return;
        }
        if (other.level() != self.level()) {
            callback.setReturnValue(false);
            return;
        }
        Vec3 from = self.getEyePosition();
        Vec3 to = other.getEyePosition();
        callback.setReturnValue(to.distanceTo(from) <= 128.0
                && self.level()
                                .clip(new net.minecraft.world.level.ClipContext(
                                        from,
                                        to,
                                        net.minecraft.world.level.ClipContext.Block.COLLIDER,
                                        net.minecraft.world.level.ClipContext.Fluid.NONE,
                                        self))
                                .getType()
                        == net.minecraft.world.phys.HitResult.Type.MISS);
    }

    /**
     * <b>A teammate is no one to attack</b> (doc 52 §4.19.20) — Minecraft's own "can this one attack that one", which a
     * goal asks of the target it already has every tick ({@code TargetGoal.canContinueToUse}) and a brain's fight asks
     * before it keeps swinging ({@code StopAttackingIfTargetInvalid}). Vanilla's own check there is its scoreboard team
     * alone, so a mob already after a body that joined its side kept after it — every blow refused. Choosing a target
     * asks this too, ahead of the allies question ({@code TargetingConditions.test}).
     */
    @Inject(method = "canAttack(Lnet/minecraft/world/entity/LivingEntity;)Z", at = @At("HEAD"), cancellable = true)
    private void entitystudio$noTeammateToAttack(
            LivingEntity target,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> callback) {
        if (com.lowdragmc.entitystudio.runtime.ai.perception.Teams.friendsByTeam(
                (LivingEntity) (Object) this, target)) {
            callback.setReturnValue(false);
        }
    }

    /**
     * <b>A driven body's stride is its mover's to step</b>, after it has moved the body — see the
     * class javadoc. Every vanilla call reaches here before the move and would feed the limbs a
     * stride of nothing, and a second one each tick besides.
     */
    @Inject(method = "calculateEntityAnimation", at = @At("HEAD"), cancellable = true)
    private void entitystudio$strideIsTheMovers(boolean includeHeight, CallbackInfo callback) {
        if (DrivenEntities.isDriven((LivingEntity) (Object) this)) {
            callback.cancel();
        }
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
     * <p>What it costs when it is missing is on {@code EntityMixin}: vanilla eases a body we draw
     * from the server's frames toward a position a frame older than those.
     */
    @Inject(method = "lerpTo", at = @At("HEAD"), cancellable = true)
    private void entitystudio$moverTakesTheReplicatedPosition(
            double x, double y, double z, float yRot, float xRot, int steps, CallbackInfo callback) {
        LivingEntity self = (LivingEntity) (Object) this;
        var mover = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(self);
        if (mover != null) {
            // the mover decides what of it to take - vanilla gets no say either way
            mover.absorbReplicatedPosition(self, x, y, z, yRot, xRot, steps);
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

    /**
     * <b>A dead body something on it still holds stays</b> (doc 52 §4.18.7, {@code BodyDeaths}): the tick that would take it
     * away counts on and takes nothing — as {@code tickDeath} does every tick before that one.
     */
    @Inject(method = "tickDeath", at = @At("HEAD"), cancellable = true)
    private void entitystudio$heldBodiesStay(CallbackInfo callback) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (com.lowdragmc.entitystudio.runtime.body.BodyDeaths.holds(self)) {
            self.deathTime++;
            callback.cancel();
        }
    }
}
