package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;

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
 * <h2>⚠️ Vanilla's replicated position must not move a driven body, on any entity</h2>
 *
 * <p>This used to be an {@code @Override} on {@code StudioEntity} and nowhere else — which was
 * correct while our own entity class was the only thing that could carry a mover, and became a
 * <b>silent, severe bug</b> the moment a prefab could be mounted on anything: a <i>player</i>
 * wearing a character is the ordinary case. A driven body is drawn on a watching client from the
 * server's frames on our own channel ({@code MovementComponent.presentReplicated}); vanilla's
 * {@code lerpTo} running as well would ease the same body toward a position a frame older than
 * that, every few ticks — two answers drawing one body.
 */
@Mixin(Entity.class)
public abstract class EntityMixin implements IESEntity {

    /**
     * Hands a replicated position to whatever mover is driving this entity, and takes vanilla out of
     * the loop while it does.
     *
     * <p>Cancelled rather than followed, because the mover decides what of it to take: an
     * autonomous copy has already simulated past what this packet describes, and a watching copy is
     * drawn from the server's frames instead — only the look angles in it are news to either.
     *
     * <p>Falls through to vanilla when there is no mover, which is every entity in the world bar a
     * handful.
     */
    @Inject(method = "lerpTo", at = @At("HEAD"), cancellable = true)
    private void entitystudio$moverTakesTheReplicatedPosition(
            double x, double y, double z, float yRot, float xRot, int steps, CallbackInfo callback) {
        Entity self = (Entity) (Object) this;
        MovementComponent mover = ESEntityRuntime.drivingMover(self);
        if (mover != null) {
            mover.absorbReplicatedPosition(self, x, y, z, yRot, xRot, steps);
            callback.cancel();
        }
    }

    /**
     * <b>What the blocks a body is standing in did to its velocity.</b>
     *
     * <p>{@code checkInsideBlocks} is vanilla's own name for "every block this entity overlaps now
     * gets to touch it": bubble columns, honey, cobwebs, berry bushes, soul sand's own push. Every
     * one of them works by writing {@code deltaMovement}, and for a driven body that write has to
     * become a layered move or it is simply overwritten by the mover on the same tick.
     *
     * <h2>⚠️ Why here and not at the tick boundary</h2>
     *
     * <p>{@code MovementComponent.absorbExternalPush} already diffs {@code deltaMovement} across the
     * tick, and it catches knockback, explosions and fireworks — what other bodies and the server write
     * <i>between</i> ticks, the server's to decide (doc 54 §9); the world's current is told apart there too,
     * by {@link #entitystudio$absorbWhatTheCurrentDid}. It could never catch these, because they are written <b>inside the mover's own
     * {@code Entity.move}</b>: the mover published a velocity, vanilla edited it, and the baseline
     * taken afterwards recorded the edit as the mover's own. The push was absorbed into the
     * comparison instead of into the body. Measured: a player in a bubble column <b>sank</b>.
     *
     * <p>Bracketing this method and nothing else is what makes the answer exact rather than close.
     * Vanilla's collision zeroing runs <i>before</i> it ({@code Entity.move}, the
     * {@code horizontalCollision} branch) and the block speed multiplier runs <i>after</i> it — and
     * the solver already models both, so folding either into a "push" would double-count it. What is
     * left between the two is exactly the set of writes nothing else accounts for.
     */
    @Unique
    private net.minecraft.world.phys.Vec3 entitystudio$beforeBlocksTouched;

    @Inject(method = "checkInsideBlocks", at = @At("HEAD"))
    private void entitystudio$rememberBeforeBlocksTouch(CallbackInfo callback) {
        Entity self = (Entity) (Object) this;
        entitystudio$beforeBlocksTouched =
                com.lowdragmc.entitystudio.runtime.movement.DrivenEntities.isDriven(self)
                        ? self.getDeltaMovement() : null;
    }

    // ---- a body standing in a frame of its own (doc 43, R9.6) ----

    /** See {@link IESEntity#esBodyFrame}: null for every body standing the world's way up. */
    @Unique
    @org.jetbrains.annotations.Nullable
    private com.lowdragmc.entitystudio.runtime.movement.MovementView entitystudio$bodyFrame;

    /**
     * {@inheritDoc}
     *
     * <p><b>A rider is in its mount's frame</b> when it has none of its own: a body carried up a wall
     * is carried turned — seated along the mount's up ({@link #entitystudio$seatedAlongTheMountsUp}),
     * its eyes, its look, its box and its drawing all the mount's way up, and a camera riding it
     * turned over with it ({@code GravityView} asks the same question).
     */
    @Override
    @org.jetbrains.annotations.Nullable
    public com.lowdragmc.entitystudio.runtime.movement.MovementView esBodyFrame() {
        if (entitystudio$bodyFrame != null) {
            return entitystudio$bodyFrame;
        }
        Entity vehicle = ((Entity) (Object) this).getVehicle();
        return vehicle == null ? null : IESEntity.of(vehicle).esBodyFrame();
    }

    /**
     * <b>A rider is seated along its turned mount's up</b> (doc 43): vanilla works the seat out as
     * an offset turned by the mount's yaw about the world's up, and the rider's own attachment the
     * same way — both are in the mount's frame when the mount stands in one, and are turned out of
     * it here, the way they were worked out.
     */
    @Inject(method = "positionRider(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity$MoveFunction;)V",
            at = @At("HEAD"), cancellable = true)
    private void entitystudio$seatedAlongTheMountsUp(Entity passenger, Entity.MoveFunction place,
                                                     CallbackInfo callback) {
        org.joml.Vector3f up = entitystudio$turnedUp();
        if (up == null) {
            return;
        }
        Entity self = (Entity) (Object) this;
        net.minecraft.world.phys.Vec3 seat = self.getPassengerRidingPosition(passenger).subtract(self.position())
                .subtract(passenger.getVehicleAttachmentPoint(self));
        org.joml.Vector3f offset = com.lowdragmc.entitystudio.core.movement.MovementUtils.localToWorld(up,
                new org.joml.Vector3f((float) seat.x, (float) seat.y, (float) seat.z));
        place.accept(passenger, self.getX() + offset.x, self.getY() + offset.y, self.getZ() + offset.z);
        callback.cancel();
    }

    @Override
    public void esSetBodyFrame(
            @org.jetbrains.annotations.Nullable com.lowdragmc.entitystudio.runtime.movement.MovementView frame) {
        entitystudio$bodyFrame = frame;
    }

    /**
     * The body's up as the simulation has it when that is not the world's, else null — the question
     * every hook below asks first, and answers with a field read for every entity nothing turned.
     */
    @Unique
    @org.jetbrains.annotations.Nullable
    private org.joml.Vector3f entitystudio$turnedUp() {
        return esTurnedUp();
    }

    /**
     * <b>The eyes are up the body's up</b>, not up the world's. {@code getEyePosition} is where
     * every look starts — the crosshair's ray, reach, line of sight, what a projectile is fired
     * from — so a body standing on a wall with its eyes a metre and a half above its feet in the
     * world's sense would be looking out of the wall.
     *
     * <p>⚠️ {@code getEyeY()} is {@code final} and still the world's, and it has its own readers
     * (drowning, {@code updateFluidOnEyes}, a mob's line of sight). Those are doc 43's list of
     * what is still the world's up, and are fixed where they are met.
     */
    @Inject(method = "getEyePosition()Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
    private void entitystudio$eyesUpTheBodysUp(
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.phys.Vec3> callback) {
        org.joml.Vector3f up = entitystudio$turnedUp();
        if (up == null) {
            return;
        }
        Entity self = (Entity) (Object) this;
        double eye = self.getEyeHeight();
        callback.setReturnValue(new net.minecraft.world.phys.Vec3(self.getX() + up.x * eye,
                self.getY() + up.y * eye, self.getZ() + up.z * eye));
    }

    /** {@link #entitystudio$eyesUpTheBodysUp}, part way between two ticks. */
    @Inject(method = "getEyePosition(F)Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
    private void entitystudio$eyesUpTheBodysUpBetweenTicks(
            float partialTicks,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.phys.Vec3> callback) {
        org.joml.Vector3f up = entitystudio$turnedUp();
        if (up == null) {
            return;
        }
        Entity self = (Entity) (Object) this;
        double eye = self.getEyeHeight();
        callback.setReturnValue(new net.minecraft.world.phys.Vec3(
                net.minecraft.util.Mth.lerp(partialTicks, self.xo, self.getX()) + up.x * eye,
                net.minecraft.util.Mth.lerp(partialTicks, self.yo, self.getY()) + up.y * eye,
                net.minecraft.util.Mth.lerp(partialTicks, self.zo, self.getZ()) + up.z * eye));
    }

    /**
     * <b>A look is measured in the body's frame</b>: {@code xRot}/{@code yRot} are the control
     * rotation, and on a turned body that is as its own up sees it (doc 43) — so the mouse turns
     * about the body's up and the pitch clamp is against it, with nothing else changed. What the
     * rest of the game reads as a direction in the world is turned out of that frame here, which is
     * {@code getViewVector}, {@code getLookAngle} and {@code getUpVector} all at once.
     *
     * <p>⚠️ Vanilla AI computes look angles from world directions ({@code LookControl}), so a
     * turned mob run by its own AI looks the wrong way — on doc 43's list with the rest of it.
     */
    @Inject(method = "calculateViewVector", at = @At("RETURN"), cancellable = true)
    private void entitystudio$lookOutOfTheBodysFrame(
            float xRot, float yRot,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.phys.Vec3> callback) {
        org.joml.Vector3f up = entitystudio$turnedUp();
        if (up == null) {
            return;
        }
        net.minecraft.world.phys.Vec3 local = callback.getReturnValue();
        org.joml.Vector3f world = com.lowdragmc.entitystudio.core.movement.MovementUtils.localToWorld(up,
                new org.joml.Vector3f((float) local.x, (float) local.y, (float) local.z));
        callback.setReturnValue(new net.minecraft.world.phys.Vec3(world.x, world.y, world.z));
    }

    /**
     * <b>The box stands along the body's up</b> (doc 43, R9.4): a body on a wall is as tall as it is
     * along the wall's normal, and everything that asks the entity for its box — another entity
     * walking into it, an arrow, a sword, whether it fits somewhere — should find the body where it
     * is drawn and swept. The box a turned body is swept with is turned ({@code OrientedMover}); this
     * is the world box around it, which for a body on any of the six faces of a block is that same
     * box exactly.
     *
     * <p>⚠️ {@code Entity}'s constructor calls this before anything could have turned the body, which
     * is why the frame is read from a field that is simply null then.
     */
    @Inject(method = "makeBoundingBox", at = @At("RETURN"), cancellable = true)
    private void entitystudio$boxAlongTheBodysUp(
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.phys.AABB> callback) {
        org.joml.Vector3f up = entitystudio$turnedUp();
        if (up == null) {
            return;
        }
        Entity self = (Entity) (Object) this;
        var box = new com.lowdragmc.entitystudio.core.movement.sweep.OrientedBox().standing(
                self.getX(), self.getY(), self.getZ(),
                com.lowdragmc.entitystudio.core.movement.MovementUtils.worldToGravity(up, new org.joml.Quaternionf()),
                self.getBbWidth() * 0.5, self.getBbHeight() * 0.5);
        callback.setReturnValue(new net.minecraft.world.phys.AABB(
                box.x - box.reach(0), box.y - box.reach(1), box.z - box.reach(2),
                box.x + box.reach(0), box.y + box.reach(1), box.z + box.reach(2)));
    }

    /**
     * <b>The fluid over a turned body's eyes is the one at its eyes</b> (doc 43) — what drowning, a
     * swimmer's breath and the fog under water all read ({@code updateFluidOnEyes}). Vanilla takes
     * the feet's x and z and the eyes' height above them the world's way up: on a ceiling that is
     * inside the ceiling, on a wall a body's length along it. Its fluid is still measured the world's
     * way, as fluids are (see {@code MoveEnvSampler.sample}).
     */
    @WrapOperation(method = "updateFluidOnEyes",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getEyeY()D"))
    private double entitystudio$theEyesHeight(Entity self, Operation<Double> original) {
        return entitystudio$turnedUp() == null ? original.call(self) : self.getEyePosition().y;
    }

    /** {@link #entitystudio$theEyesHeight}: and the block the eyes are in. */
    @WrapOperation(method = "updateFluidOnEyes", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;containing(DDD)Lnet/minecraft/core/BlockPos;"))
    private net.minecraft.core.BlockPos entitystudio$theBlockAtTheEyes(double x, double y, double z,
                                                                      Operation<net.minecraft.core.BlockPos> original) {
        if (entitystudio$turnedUp() == null) {
            return original.call(x, y, z);
        }
        net.minecraft.world.phys.Vec3 eye = ((Entity) (Object) this).getEyePosition();
        return original.call(eye.x, y, eye.z);
    }

    /**
     * <b>What a body stands on is under its feet along its down</b> (doc 43, R9.5). The one method
     * behind {@code getOnPos}, {@code getOnPosLegacy} and {@code getBlockPosBelowThatAffectsMyMovement},
     * so whatever asks the entity what it is standing on hears the wall a body stands on: the
     * particles a sprint kicks up, the block an advancement's "stepping on" matches, the ground a
     * warden or a breeze reads.
     *
     * <p>⚠️ Without vanilla's supporting block ({@code mainSupportingBlockPos}), which is found under
     * the world box — for a turned body, under whatever it happens to be beside.
     */
    @Inject(method = "getOnPos(F)Lnet/minecraft/core/BlockPos;", at = @At("HEAD"), cancellable = true)
    private void entitystudio$standsOnWhatIsUnderItsFeet(
            float below,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.core.BlockPos> callback) {
        org.joml.Vector3f up = entitystudio$turnedUp();
        if (up == null) {
            return;
        }
        Entity self = (Entity) (Object) this;
        callback.setReturnValue(net.minecraft.core.BlockPos.containing(self.getX() - up.x * below,
                self.getY() - up.y * below, self.getZ() - up.z * below));
    }

    /**
     * <b>What the block a driven body lands on does to it</b> — a slime block's bounce, a bed's —
     * reaches the mover ({@code EntityMovementTarget.landOn}).
     *
     * <p>The same shape of problem as {@link #entitystudio$absorbWhatTheBlocksDid} and a different
     * moment: {@code updateEntityAfterFallOn} runs inside the mover's own {@code Entity.move} but
     * before {@code checkInsideBlocks}, outside that bracket, so the bounce was recorded as the
     * mover's own velocity and written over on the next tick.
     */
    @WrapOperation(method = "move", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/Block;updateEntityAfterFallOn(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/entity/Entity;)V"))
    private void entitystudio$landingReachesTheMover(net.minecraft.world.level.block.Block block,
                                                     net.minecraft.world.level.BlockGetter level,
                                                     Entity entity, Operation<Void> original) {
        if (!com.lowdragmc.entitystudio.runtime.movement.DrivenEntities.isDriven(entity)) {
            original.call(block, level, entity);
            return;
        }
        com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget.landOn(entity,
                com.lowdragmc.entitystudio.core.movement.MovementUtils.WORLD_UP,
                () -> original.call(block, level, entity));
    }

    @Inject(method = "checkInsideBlocks", at = @At("TAIL"))
    private void entitystudio$absorbWhatTheBlocksDid(CallbackInfo callback) {
        net.minecraft.world.phys.Vec3 before = entitystudio$beforeBlocksTouched;
        if (before == null) {
            return;
        }
        entitystudio$beforeBlocksTouched = null;
        Entity self = (Entity) (Object) this;
        MovementComponent mover = ESEntityRuntime.drivingMover(self);
        if (mover != null) {
            mover.absorbWorldPush(self.getDeltaMovement().subtract(before));
        }
    }

    /**
     * <b>The current a driven body is in</b> — the one shove from the world that is written <i>between</i> the body's
     * ticks ({@code baseTick}), where {@code MovementComponent.absorbExternalPush} reads everything else that wrote
     * there, and everything else is somebody else's: another body, a blow, a blast, which only the server decides. A
     * current is the world's, the same water on both ends, so it is told apart here, where vanilla writes it, and
     * handed over as {@link #entitystudio$absorbWhatTheBlocksDid} hands over what the blocks did.
     *
     * <p>Without it the client steering a swimmer would take no current at all, since it takes nothing else written
     * between its ticks, while the server took it as a shove and corrected the client downstream.
     */
    @Unique
    private net.minecraft.world.phys.Vec3 entitystudio$beforeTheCurrent;

    @Inject(method = "updateInWaterStateAndDoFluidPushing", at = @At("HEAD"))
    private void entitystudio$rememberBeforeTheCurrent(
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> callback) {
        Entity self = (Entity) (Object) this;
        entitystudio$beforeTheCurrent =
                com.lowdragmc.entitystudio.runtime.movement.DrivenEntities.isDriven(self) ? self.getDeltaMovement() : null;
    }

    @Inject(method = "updateInWaterStateAndDoFluidPushing", at = @At("RETURN"))
    private void entitystudio$absorbWhatTheCurrentDid(
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> callback) {
        net.minecraft.world.phys.Vec3 before = entitystudio$beforeTheCurrent;
        if (before == null) {
            return;
        }
        entitystudio$beforeTheCurrent = null;
        Entity self = (Entity) (Object) this;
        MovementComponent mover = ESEntityRuntime.drivingMover(self);
        if (mover != null) {
            mover.absorbWorldPush(self.getDeltaMovement().subtract(before));
        }
    }
}
