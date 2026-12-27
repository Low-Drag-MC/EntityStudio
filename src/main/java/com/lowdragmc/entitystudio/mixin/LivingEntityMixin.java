package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.core.ability.VanillaRule;
import com.lowdragmc.entitystudio.runtime.ability.VanillaDamageBridge;
import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import com.lowdragmc.entitystudio.runtime.body.BodyDeaths;
import com.lowdragmc.entitystudio.runtime.collision.LineOfSight;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.BodyFacing;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import com.lowdragmc.entitystudio.runtime.movement.VanillaLayeredMoves;
import com.lowdragmc.entitystudio.runtime.player.PlayerFacing;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Turns off vanilla's velocity integrator for a body an EntityStudio mover is driving, and mixes a body's layered moves
 * into it when none is.
 *
 * <p>{@code LivingEntity.travel} is the whole of vanilla's movement (gravity, drag, water and lava physics, elytra,
 * the walk speed attribute) and the {@code move(MoverType.SELF, …)} that applies it. Our solver produces the same
 * kind of answer through the same {@code move}, so with both running the body is integrated twice.
 *
 * <p>Cancelling on both sides is required. On the client the local player runs {@code travel} from {@code aiStep}. On
 * the server {@code ServerPlayer.tick()} does not call {@code super.tick()}: the {@code LivingEntity} chain runs from
 * {@code doTick()}, which the connection tick calls after the level tick our mover ran in, so vanilla would integrate
 * the player a second time and that would be what {@code ServerEntity} broadcasts as the velocity.
 *
 * <p>{@code calculateEntityAnimation} is the mover's too. It drives {@code walkAnimation}, the limb swing every vanilla
 * renderer reads, and measures the stride as how far the entity has come since the level last took its old position.
 * Calling it from this hook never worked: the mover moves the body after the entity's own tick
 * ({@code EntityTickEvent.Post}), so here the entity had not moved yet, the stride read 0, and every driven body drawn
 * with vanilla's model walked with its legs still. The mover now strides the limbs itself once it has moved the body
 * ({@code MovementComponent.strideVanillaLimbs}), and vanilla's own calls (from {@code travel},
 * {@code RemotePlayer.tick} and the rest) are skipped ({@link #entitystudio$strideIsTheMovers}).
 *
 * <p>What this gives up, for driven bodies only, is now short. Elytra and creative flight, ladders, levitation,
 * slow-falling, dolphin's grace and the water-movement-efficiency and movement-speed attributes are reimplemented as
 * modes and {@code MoveEnv} facts (README §6.8). What is left is the block-slipperiness curve, which
 * {@code WalkingMode} models as a grip term rather than transcribing. Writes to {@code deltaMovement} from the side
 * become layered moves ({@code MovementComponent.absorbWorldPush} for what the body's own move meets, such as bubble
 * columns and slime; {@code absorbExternalPush} for everything written between ticks), so knockback, fireworks,
 * explosions, currents and one entity shoving another all reach a driven body, put on the steering client's frames by
 * the server (doc 54 §9). That is why this class carries no knockback injection.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {

    /**
     * The sound a struck body makes, as loud as its {@link com.lowdragmc.entitystudio.core.ability.VanillaRule#HURT_SOUND}
     * says — Minecraft plays it on each client as the damage event arrives, whatever struck it.
     */
    @ModifyArg(
            method = "handleDamageEvent",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/LivingEntity;playSound(Lnet/minecraft/sounds/SoundEvent;FF)V"),
            index = 1)
    private float entitystudio$hurtSoundAsTheBodySays(float volume) {
        return volume * VanillaDamageBridge.factor((LivingEntity) (Object) this, VanillaRule.HURT_SOUND);
    }

    /**
     * A driven body's wing is its mover's to keep open ({@code CharacterMoveBlock.gliding}), published as this flag
     * every tick ({@code MovementComponent.publishVanillaFlags}). The rest of {@code updateFallFlying} still runs on
     * the flag it reads: the elytra's durability and its glide event, the server's alone, once a lived tick and never
     * on a replay, which runs no vanilla tick.
     */
    @WrapOperation(
            method = "updateFallFlying",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;setSharedFlag(IZ)V"))
    private void entitystudio$theWingIsTheMovers(LivingEntity self, int flag, boolean set, Operation<Void> original) {
        if (!DrivenEntities.isDriven(self)) {
            original.call(self, flag, set);
        }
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
     * With no mover of ours, the body's layered moves (a montage's root motion) are mixed into vanilla's travel, on the
     * copy that moves the body ({@link VanillaLayeredMoves#drives}). Taken at the call rather than in {@code travel}: a
     * mob with one of its own (a ghast, a phantom, a fish in water) never reaches {@code LivingEntity}'s , so
     * one a mover drives is stopped here too. A player's own is not: it moves them only through {@code LivingEntity}'s,
     * and sees to their fall and their elytra while they fly.
     */
    @WrapOperation(
            method = {"aiStep", "travelRidden"},
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/LivingEntity;travel(Lnet/minecraft/world/phys/Vec3;)V"))
    private void entitystudio$layeredMovesTravel(LivingEntity self, Vec3 travelVector, Operation<Void> original) {
        boolean driven = DrivenEntities.isDriven(self);
        if (driven && !(self instanceof Player)) {
            return;
        }
        VanillaLayeredMoves moves = IESEntity.of(self).esLayeredMoves();
        if (moves == null || driven || !VanillaLayeredMoves.drives(self)) {
            original.call(self, travelVector);
            return;
        }
        original.call(self, moves.beforeTravel(travelVector));
        moves.afterTravel();
    }

    /**
     * {@code travel}'s other door, taken instead of it when a player rides the body ({@code aiStep}): the steering
     * client's copy travels, and every other copy has its velocity zeroed, which on a vehicle a mover drives is a
     * write the mover would read as a shove. The mover moves a driven vehicle on every copy (doc 80 §4.1.2).
     */
    @Inject(method = "travelRidden", at = @At("HEAD"), cancellable = true)
    private void entitystudio$aDrivenVehicleIsTheMovers(Player player, Vec3 travelVector, CallbackInfo callback) {
        if (DrivenEntities.isDriven((LivingEntity) (Object) this)) {
            callback.cancel();
        }
    }

    /**
     * Line of sight is from eyes to eyes (doc 43). Vanilla takes each body's feet and its eyes' height above them the
     * world's way up, which for a body on a ceiling is inside the ceiling: it saw nothing and nothing saw it. When
     * either body is turned, both are asked where their eyes are.
     */
    @Inject(method = "hasLineOfSight", at = @At("HEAD"), cancellable = true)
    private void entitystudio$eyesToEyes(Entity other, CallbackInfoReturnable<Boolean> callback) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (IESEntity.of(self).esTurnedUp() == null && IESEntity.of(other).esTurnedUp() == null) {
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
                                .clip(new ClipContext(
                                        from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self))
                                .getType()
                        == HitResult.Type.MISS);
    }

    /**
     * Nor through what hides a body from ES's own sight ({@link LineOfSight}): a scene's wall, a crate. Asked once
     * vanilla's blocks let it through, and around the eyes-to-eyes answer above.
     */
    @WrapMethod(method = "hasLineOfSight")
    private boolean entitystudio$notThroughColliders(Entity other, Operation<Boolean> original) {
        LivingEntity self = (LivingEntity) (Object) this;
        return original.call(other)
                && LineOfSight.nothingBetween(self.level(), self.getEyePosition(), other.getEyePosition(), self, other);
    }

    /**
     * A teammate is no one to attack (doc 52 §4.19.20). Minecraft's own "can this one attack that one", which a goal
     * asks of the target it already has every tick ({@code TargetGoal.canContinueToUse}) and a brain's fight asks
     * before it keeps swinging ({@code StopAttackingIfTargetInvalid}). Vanilla checks only its scoreboard team there,
     * so a mob already after a body that joined its side kept after it, every blow refused. Choosing a target asks this
     * too, ahead of the allies question ({@code TargetingConditions.test}).
     */
    @Inject(method = "canAttack(Lnet/minecraft/world/entity/LivingEntity;)Z", at = @At("HEAD"), cancellable = true)
    private void entitystudio$noTeammateToAttack(LivingEntity target, CallbackInfoReturnable<Boolean> callback) {
        if (Teams.friendsByTeam((LivingEntity) (Object) this, target)) {
            callback.setReturnValue(false);
        }
    }

    /**
     * A driven body's stride is its mover's to step, after it has moved the body (see the class Javadoc). Every vanilla
     * call reaches here before the move and would feed the limbs a stride of nothing, and a second one each tick
     * besides.
     */
    @Inject(method = "calculateEntityAnimation", at = @At("HEAD"), cancellable = true)
    private void entitystudio$strideIsTheMovers(boolean includeHeight, CallbackInfo callback) {
        if (DrivenEntities.isDriven((LivingEntity) (Object) this)) {
            callback.cancel();
        }
    }

    /**
     * The replicated position goes to the mover on a living entity too. {@code LivingEntity.lerpTo} overrides
     * {@code Entity.lerpTo} without calling {@code super}, so {@code EntityMixin}'s injection never runs for a mob or a
     * player, which is every entity anybody actually wears a character prefab on (the same trap {@code EntityMixin}
     * records for {@code Entity.tick}). Without it vanilla eases a body we draw from the server's frames toward a
     * position a frame older than those.
     */
    @Inject(method = "lerpTo", at = @At("HEAD"), cancellable = true)
    private void entitystudio$moverTakesTheReplicatedPosition(
            double x, double y, double z, float yRot, float xRot, int steps, CallbackInfo callback) {
        LivingEntity self = (LivingEntity) (Object) this;
        var mover = ESEntityRuntime.drivingMover(self);
        if (mover != null) {
            // the mover decides what of it to take - vanilla gets no say either way
            mover.absorbReplicatedPosition(self, x, y, z, yRot, xRot, steps);
            callback.cancel();
        }
    }

    /**
     * A driven body's facing is its mover's, whatever vanilla just decided. {@code LivingEntity.tick()} ends by easing
     * {@code yBodyRot} toward the direction travelled since last tick ({@code tickHeadTurn}). That rule and ours answer
     * the same question and disagree exactly where it matters: a strafing character, a body held to the camera, a turn
     * not finished. With two writers the one that ran first loses.
     *
     * <p>A re-assert, not a cancel. On clients and for every mob on the server our mover already runs after this method
     * ({@code EntityTickEvent} fires at the call site in {@code tickNonPassenger}), so this writes the value already
     * there. It exists for the server's player: {@code ServerPlayer.tick()} does not call {@code super.tick()}, and the
     * {@code LivingEntity} chain runs from {@code doTick()}, which the connection tick calls after the level tick our
     * mover ran in. So on the server alone vanilla ran second, and the server's record of which way a player's body
     * pointed was vanilla's guess while every client had the mover's. The server reads it, e.g. for which side a hit
     * came from ({@code EsDamage.angleFrom}).
     *
     * <p>Cancelling {@code tickHeadTurn} instead costs more: it is {@code protected} and {@code Mob} overrides it (its
     * {@code BodyRotationControl} is where a mob's body angle comes from), so it would take two injections, and it
     * would drop the {@code animStep} negation that makes a vanilla model's legs swing backwards when it walks
     * backwards.
     *
     * <p>A body no mover drives is held the same way to the facing its layered moves turn it to, on every copy: the one
     * moving it published that facing ({@link IESEntity#esRootMotionYaw}), and {@code tickHeadTurn} would turn it
     * toward its travel instead. Its layered moves see their tick out here too ({@link VanillaLayeredMoves#afterTick}),
     * and then a player's body facing a way of its own publishes the tick's hold ({@link BodyFacing#afterTick}) — its
     * own because it is switched off the view, a Turn Window holds it, or its facing settings turn it
     * ({@link PlayerFacing#endOfTick}, doc 89).
     */
    @Inject(method = "tick", at = @At("TAIL"))
    private void entitystudio$endOfTheTick(CallbackInfo callback) {
        LivingEntity self = (LivingEntity) (Object) this;
        IESEntity body = IESEntity.of(self);
        // also under a mover switched on since they were queued
        VanillaLayeredMoves moves = body.esLayeredMoves();
        if (moves != null) {
            moves.afterTick();
        }
        PlayerFacing.endOfTick(self);
        if (body.esBodyFacing() != null) {
            BodyFacing.afterTick(self);
        }
        MovementView mover = DrivenEntities.drivingMover(self);
        if (mover != null) {
            self.yBodyRot = mover.yaw();
            return;
        }
        float animated = body.esRootMotionYaw();
        if (!Float.isNaN(animated)) {
            self.yBodyRot = animated;
        }
    }

    /**
     * A dead body that something on it still holds stays (doc 52 §4.18.7, {@code BodyDeaths}): the tick that would take
     * it away counts on and takes nothing, as {@code tickDeath} does every tick before that one.
     */
    @Inject(method = "tickDeath", at = @At("HEAD"), cancellable = true)
    private void entitystudio$heldBodiesStay(CallbackInfo callback) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (BodyDeaths.holds(self)) {
            self.deathTime++;
            callback.cancel();
        }
    }
}
