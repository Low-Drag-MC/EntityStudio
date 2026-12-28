package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.sweep.OrientedBox;
import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.MovedBetweenTicks;
import com.lowdragmc.entitystudio.runtime.movement.*;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodies;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Makes every entity an {@link IESEntity}, and gives every entity the proxy-smoothing path.
 *
 * <p>The interface is defaults reading a data attachment, and the only state this adds to {@code Entity} is the two
 * fields below (a turned body's frame, a velocity held across one call), so an entity carrying nothing pays next to
 * nothing. That is why it can be applied this broadly: a base class or a marker interface mods opt into would mean
 * vanilla mobs could never wear EntityStudio content, and "wings on a pig" is the case this layer exists for. A mixin
 * because nothing else can make a class you do not own implement an interface, or intercept {@code lerpTo} on one.
 *
 * <p>Ticking is not done here. Injecting into {@code Entity.tick} misses eight vanilla families that override
 * {@code tick()} without calling {@code super} ({@code Display}, {@code Interaction}, {@code Marker},
 * {@code EndCrystal}, {@code BlockAttachedEntity} and so item frames and paintings, {@code FallingBlockEntity},
 * {@code PrimedTnt}, {@code AbstractMinecart}): a mount on any of them was accepted, replicated, and then silently did
 * nothing. {@code EntityTickEvent.Post} fires at the call site in {@code tickNonPassenger} and reaches all of them
 * ({@code ESEntityTicker}).
 *
 * <p>Vanilla's replicated position must not move a driven body, on any entity. This was once an override on
 * {@code StudioEntity} only, which broke silently as soon as a prefab could be mounted on anything (a player wearing a
 * character is the ordinary case): a watching client draws a driven body from the server's frames on our own channel
 * ({@code MovementComponent.presentReplicated}), and vanilla's {@code lerpTo} would also ease it toward a position a
 * frame older than that — two answers drawing one body.
 */
@Mixin(Entity.class)
public abstract class EntityMixin implements IESEntity {

    /**
     * Hands a replicated position to the mover driving this entity instead of vanilla. Cancelled rather than followed
     * because the mover decides what to take: an autonomous copy has already simulated past this packet and a
     * watching copy is drawn from the server's frames, so only the look angles are news to either. Without a mover
     * (nearly every entity) vanilla runs. {@code LivingEntity.lerpTo} does not call super, so {@code LivingEntityMixin}
     * repeats this.
     */
    @Inject(method = "lerpTo", at = @At("HEAD"), cancellable = true)
    private void entitystudio$moverTakesTheReplicatedPosition(
            double x, double y, double z, float yRot, float xRot, int steps, CallbackInfo callback) {
        Entity self = (Entity) (Object) this;
        MovementComponent mover = ESEntityRuntime.drivingMover(self);
        if (mover != null) {
            mover.absorbReplicatedPosition(self, x, y, z, yRot, xRot, steps);
            callback.cancel();
        } else if (RigidBodies.drivesEntity(self)) {
            // its root body moves it, where MineBox3D's copy of the server's is (doc 56 §21.7 #14)
            callback.cancel();
        }
    }

    /**
     * What the blocks a driven body stands in did to its velocity. {@code checkInsideBlocks} is where every block the
     * entity overlaps touches it (bubble columns, honey, cobwebs, berry bushes, soul sand), each by writing
     * {@code deltaMovement}; for a driven body that write has to become a layered move, or the mover overwrites it on
     * the same tick.
     *
     * <p>Not left to {@code MovementComponent.absorbExternalPush}, which diffs {@code deltaMovement} across the tick
     * and catches what is written between ticks (knockback, explosions, fireworks, currents; doc 54 §9). These are
     * written inside the mover's own {@code Entity.move}, so the baseline taken afterwards recorded them as the
     * mover's own velocity and the push was lost: a player in a bubble column sank.
     *
     * <p>Bracketed this tightly so nothing is counted twice: vanilla's collision zeroing (the
     * {@code horizontalCollision} branch of {@code Entity.move}) runs before it and the block speed multiplier after
     * it, and the solver models both, so folding either into a push would count it twice. {@code Block.stepOn}, which
     * runs between the two, is not run here for the mover's own moves ({@link #entitystudio$stepOnOncePerFrame}).
     */
    @Unique
    private Vec3 entitystudio$beforeBlocksTouched;

    @Inject(method = "checkInsideBlocks", at = @At("HEAD"))
    private void entitystudio$rememberBeforeBlocksTouch(CallbackInfo callback) {
        Entity self = (Entity) (Object) this;
        entitystudio$beforeBlocksTouched = DrivenEntities.isDriven(self) ? self.getDeltaMovement() : null;
    }

    // ---- a body standing in a frame of its own (doc 43, R9.6) ----

    /** See {@link IESEntity#esBodyFrame}: null for every body standing the world's way up. */
    @Unique
    @Nullable
    private MovementView entitystudio$bodyFrame;

    /**
     * {@inheritDoc}
     *
     * <p>A rider with no frame of its own is in its mount's: a body carried up a wall is carried turned — seated along
     * the mount's up ({@link #entitystudio$seatedAlongTheMountsUp}), its eyes, look, box and drawing the mount's way
     * up, and a camera riding it turned over with it ({@code GravityView} asks the same question).
     */
    @Override
    @Nullable
    public MovementView esBodyFrame() {
        if (entitystudio$bodyFrame != null) {
            return entitystudio$bodyFrame;
        }
        Entity vehicle = ((Entity) (Object) this).getVehicle();
        return vehicle == null ? null : IESEntity.of(vehicle).esBodyFrame();
    }

    /**
     * A rider is seated along its turned mount's up (doc 43). Vanilla works out the seat, and the rider's own
     * attachment point, as offsets turned by the mount's yaw about the world's up; when the mount stands in a frame
     * both are in that frame, so they are turned out of it here.
     */
    @Inject(
            method =
                    "positionRider(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity$MoveFunction;)V",
            at = @At("HEAD"),
            cancellable = true)
    private void entitystudio$seatedAlongTheMountsUp(
            Entity passenger, Entity.MoveFunction place, CallbackInfo callback) {
        Vector3f up = entitystudio$turnedUp();
        if (up == null) {
            return;
        }
        Entity self = (Entity) (Object) this;
        Vec3 seat = self.getPassengerRidingPosition(passenger)
                .subtract(self.position())
                .subtract(passenger.getVehicleAttachmentPoint(self));
        Vector3f offset = MovementUtils.localToWorld(up, new Vector3f((float) seat.x, (float) seat.y, (float) seat.z));
        place.accept(passenger, self.getX() + offset.x, self.getY() + offset.y, self.getZ() + offset.z);
        callback.cancel();
    }

    @Override
    public void esSetBodyFrame(@Nullable MovementView frame) {
        entitystudio$bodyFrame = frame;
    }

    /** See {@link IESEntity#esRootMotionYaw}: NaN for every body no animation is turning. */
    @Unique
    private float entitystudio$rootMotionYaw = Float.NaN;

    @Override
    public float esRootMotionYaw() {
        return entitystudio$rootMotionYaw;
    }

    @Override
    public void esSetRootMotionYaw(float yaw) {
        entitystudio$rootMotionYaw = yaw;
    }

    /** See {@link IESEntity#esLayeredMoves}. */
    @Unique
    @Nullable
    private VanillaLayeredMoves entitystudio$layeredMoves;

    @Override
    @Nullable
    public VanillaLayeredMoves esLayeredMoves() {
        return entitystudio$layeredMoves;
    }

    @Override
    public void esSetLayeredMoves(@Nullable VanillaLayeredMoves moves) {
        entitystudio$layeredMoves = moves;
    }

    /** See {@link IESEntity#esBodyFacing}. */
    @Unique
    @Nullable
    private BodyFacing entitystudio$bodyFacing;

    @Override
    @Nullable
    public BodyFacing esBodyFacing() {
        return entitystudio$bodyFacing;
    }

    @Override
    public void esSetBodyFacing(@Nullable BodyFacing facing) {
        entitystudio$bodyFacing = facing;
    }

    /** See {@link IESEntity#esMoveWindows}. */
    @Unique
    @Nullable
    private VanillaMoveWindows entitystudio$moveWindows;

    @Override
    @Nullable
    public VanillaMoveWindows esMoveWindows() {
        return entitystudio$moveWindows;
    }

    @Override
    public void esSetMoveWindows(@Nullable VanillaMoveWindows windows) {
        entitystudio$moveWindows = windows;
    }

    /** See {@link IESEntity#esMovedBetweenTicks}. */
    @Unique
    @Nullable
    private MovedBetweenTicks entitystudio$movedBetweenTicks;

    @Override
    @Nullable
    public MovedBetweenTicks esMovedBetweenTicks() {
        return entitystudio$movedBetweenTicks;
    }

    @Override
    public void esSetMovedBetweenTicks(@Nullable MovedBetweenTicks moved) {
        entitystudio$movedBetweenTicks = moved;
    }

    /** See {@link IESEntity#esTickReached}. */
    @Unique
    private boolean entitystudio$tickReached;

    @Override
    public boolean esTickReached() {
        return entitystudio$tickReached;
    }

    @Override
    public void esSetTickReached(boolean reached) {
        entitystudio$tickReached = reached;
    }

    /** See {@link IESEntity#esDrawnBox}. */
    @Unique
    @Nullable
    private volatile AABB entitystudio$drawnBox;

    @Override
    @Nullable
    public AABB esDrawnBox() {
        return entitystudio$drawnBox;
    }

    @Override
    public void esSetDrawnBox(@Nullable AABB box) {
        entitystudio$drawnBox = box;
    }

    /**
     * The body's up as the simulation has it when that is not the world's, else null — the question
     * every hook below asks first, and answers with a field read for every entity nothing turned.
     */
    @Unique
    @Nullable
    private Vector3f entitystudio$turnedUp() {
        return esTurnedUp();
    }

    /**
     * The eyes are along the body's up, not the world's. {@code getEyePosition} is where every look starts (the
     * crosshair's ray, reach, line of sight, what a projectile is fired from), so a body on a wall with its eyes above
     * its feet in the world's sense would look out of the wall.
     *
     * <p>{@code getEyeY()} is {@code final} and still the world's, and has its own readers (drowning,
     * {@code updateFluidOnEyes}, a mob's line of sight). They are on doc 43's list of what is still the world's up, and
     * are fixed where they are met ({@link #entitystudio$theEyesHeight}, {@code LivingEntityMixin}'s line of sight).
     */
    @Inject(method = "getEyePosition()Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
    private void entitystudio$eyesUpTheBodysUp(CallbackInfoReturnable<Vec3> callback) {
        Vector3f up = entitystudio$turnedUp();
        if (up == null) {
            return;
        }
        Entity self = (Entity) (Object) this;
        double eye = self.getEyeHeight();
        callback.setReturnValue(new Vec3(self.getX() + up.x * eye, self.getY() + up.y * eye, self.getZ() + up.z * eye));
    }

    /** {@link #entitystudio$eyesUpTheBodysUp}, part way between two ticks. */
    @Inject(method = "getEyePosition(F)Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
    private void entitystudio$eyesUpTheBodysUpBetweenTicks(float partialTicks, CallbackInfoReturnable<Vec3> callback) {
        Vector3f up = entitystudio$turnedUp();
        if (up == null) {
            return;
        }
        Entity self = (Entity) (Object) this;
        double eye = self.getEyeHeight();
        callback.setReturnValue(new Vec3(
                Mth.lerp(partialTicks, self.xo, self.getX()) + up.x * eye,
                Mth.lerp(partialTicks, self.yo, self.getY()) + up.y * eye,
                Mth.lerp(partialTicks, self.zo, self.getZ()) + up.z * eye));
    }

    /**
     * A look is measured in the body's frame: {@code xRot}/{@code yRot} are the control rotation, which on a turned
     * body is as its own up sees it (doc 43), so the mouse turns about the body's up and the pitch clamp is against it
     * with nothing else changed. Every direction the rest of the game reads is turned out of that frame here, which
     * covers {@code getViewVector}, {@code getLookAngle} and {@code getUpVector} at once.
     *
     * <p>Vanilla AI computes look angles from world directions ({@code LookControl}), so a turned mob run by its own AI
     * looks the wrong way — on doc 43's list with the rest.
     */
    @Inject(method = "calculateViewVector", at = @At("RETURN"), cancellable = true)
    private void entitystudio$lookOutOfTheBodysFrame(float xRot, float yRot, CallbackInfoReturnable<Vec3> callback) {
        Vector3f up = entitystudio$turnedUp();
        if (up == null) {
            return;
        }
        Vec3 local = callback.getReturnValue();
        Vector3f world =
                MovementUtils.localToWorld(up, new Vector3f((float) local.x, (float) local.y, (float) local.z));
        callback.setReturnValue(new Vec3(world.x, world.y, world.z));
    }

    /**
     * The box stands along the body's up (doc 43, R9.4), so whatever asks the entity for its box (another entity
     * walking into it, an arrow, a sword, whether it fits somewhere) finds the body where it is drawn and swept. The
     * sweep itself uses a turned box ({@code OrientedMover}); this is the world box around it, which for a body on any
     * of a block's six faces is that same box exactly.
     *
     * <p>{@code Entity}'s constructor calls this before anything could have turned the body, which is why the frame is
     * read from a field that is simply null then.
     */
    @Inject(method = "makeBoundingBox", at = @At("RETURN"), cancellable = true)
    private void entitystudio$boxAlongTheBodysUp(CallbackInfoReturnable<AABB> callback) {
        Vector3f up = entitystudio$turnedUp();
        if (up == null) {
            return;
        }
        Entity self = (Entity) (Object) this;
        var box = new OrientedBox()
                .standing(
                        self.getX(),
                        self.getY(),
                        self.getZ(),
                        MovementUtils.worldToGravity(up, new Quaternionf()),
                        self.getBbWidth() * 0.5,
                        self.getBbHeight() * 0.5);
        callback.setReturnValue(new AABB(
                box.x - box.reach(0),
                box.y - box.reach(1),
                box.z - box.reach(2),
                box.x + box.reach(0),
                box.y + box.reach(1),
                box.z + box.reach(2)));
    }

    /**
     * The fluid over a turned body's eyes is the one at its eyes (doc 43): what drowning, a swimmer's breath and the
     * fog under water read ({@code updateFluidOnEyes}). Vanilla takes the feet's x and z and the eyes' height above
     * them the world's way up: on a ceiling that is inside the ceiling, on a wall a body's length along it. Its fluid
     * is still measured the world's way, as fluids are ({@code MoveEnvSampler.sample}).
     */
    @WrapOperation(
            method = "updateFluidOnEyes",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getEyeY()D"))
    private double entitystudio$theEyesHeight(Entity self, Operation<Double> original) {
        return entitystudio$turnedUp() == null ? original.call(self) : self.getEyePosition().y;
    }

    /** {@link #entitystudio$theEyesHeight}: and the block the eyes are in. */
    @WrapOperation(
            method = "updateFluidOnEyes",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/core/BlockPos;containing(DDD)Lnet/minecraft/core/BlockPos;"))
    private BlockPos entitystudio$theBlockAtTheEyes(double x, double y, double z, Operation<BlockPos> original) {
        if (entitystudio$turnedUp() == null) {
            return original.call(x, y, z);
        }
        Vec3 eye = ((Entity) (Object) this).getEyePosition();
        return original.call(eye.x, y, eye.z);
    }

    /**
     * What a body stands on is under its feet along its down (doc 43, R9.5). The one method behind {@code getOnPos},
     * {@code getOnPosLegacy} and {@code getBlockPosBelowThatAffectsMyMovement}, so whatever asks what the entity stands
     * on hears the wall it stands on: the particles a sprint kicks up, an advancement's "stepping on", the ground a
     * warden or a breeze reads.
     *
     * <p>Without vanilla's supporting block ({@code mainSupportingBlockPos}): it is found under the world box, which
     * for a turned body is under whatever it happens to be beside.
     *
     * <p>And a body a mover drives stands on a ship's block where the world has none.
     */
    @Inject(method = "getOnPos(F)Lnet/minecraft/core/BlockPos;", at = @At("HEAD"), cancellable = true)
    private void entitystudio$standsOnWhatIsUnderItsFeet(float below, CallbackInfoReturnable<BlockPos> callback) {
        Vector3f up = entitystudio$turnedUp();
        Entity self = (Entity) (Object) this;
        if (up == null) {
            BlockPos aboard = Ships.any() && DrivenEntities.isDriven(self)
                    ? Ships.blockAboard(self.level(), self.getX(), self.getY() - below, self.getZ())
                    : null;
            if (aboard != null) {
                callback.setReturnValue(aboard);
            }
            return;
        }
        callback.setReturnValue(Ships.blockAt(
                self.level(), self.getX() - up.x * below, self.getY() - up.y * below, self.getZ() - up.z * below));
    }

    /**
     * What the block a driven body lands on does to it (a slime block's bounce, a bed's) reaches the mover
     * ({@code EntityMovementTarget.landOn}). The same problem as {@link #entitystudio$absorbWhatTheBlocksDid} at a
     * different moment: {@code updateEntityAfterFallOn} runs inside the mover's own {@code Entity.move} but before
     * {@code checkInsideBlocks}, outside that bracket, so the bounce was recorded as the mover's own velocity and
     * written over on the next tick.
     */
    @WrapOperation(
            method = "move",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/Block;updateEntityAfterFallOn(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/entity/Entity;)V"))
    private void entitystudio$landingReachesTheMover(
            Block block, BlockGetter level, Entity entity, Operation<Void> original) {
        if (!DrivenEntities.isDriven(entity)) {
            original.call(block, level, entity);
            return;
        }
        EntityMovementTarget.landOn(entity, MovementUtils.WORLD_UP, () -> original.call(block, level, entity));
    }

    /**
     * The block a driven body stands on is not stepped on inside the mover's own sweeps: the mover does it once at the
     * end of each frame, with the body's velocity ({@code EntityMovementTarget.stepOnTheFloor}). A frame is several
     * sweeps, and in each {@code deltaMovement} is that sweep's displacement (a floor probe straight down, a sub-step's
     * share), so a slime block damped nothing and a magma block or turtle egg was stepped on once per sweep. Any other
     * move of the body (a piston's) steps on it as vanilla does.
     */
    @WrapOperation(
            method = "move",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/Block;stepOn(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/Entity;)V"))
    private void entitystudio$stepOnOncePerFrame(
            Block block, Level level, BlockPos pos, BlockState state, Entity entity, Operation<Void> original) {
        if (!EntityMovementTarget.isSweeping(entity)) {
            original.call(block, level, pos, state, entity);
        }
    }

    /**
     * Teammates are allies to vanilla too (doc 52 §4.19.20): where both entities are on a team of ours, Minecraft's
     * "are these on one side" hears our answer ({@code Teams.alliedByTeams}), so a vanilla mob neither picks a
     * teammate as its target nor turns on one that hurt it. Both of vanilla's ways of choosing a target ask this last —
     * a goal's ({@code TargetGoal.canAttack}) and a brain's ({@code Sensor.isEntityAttackable}), each through
     * {@code TargetingConditions.test}, which refuses an ally. Where either side is on no team of ours, vanilla's
     * scoreboard team answers.
     *
     * <p>Here rather than turning a chosen target away afterwards ({@code LivingChangeTargetEvent}): a nearest-target
     * goal refused the teammate standing nearest picks it again the next tick, and never the enemy behind it. The two
     * overrides that answer without coming here (a tamed animal by its owner, an illager by its kind) are
     * {@code TamableAnimalMixin}'s and {@code AbstractIllagerMixin}'s.
     */
    @Inject(method = "isAlliedTo(Lnet/minecraft/world/entity/Entity;)Z", at = @At("HEAD"), cancellable = true)
    private void entitystudio$teammatesAreAllies(Entity other, CallbackInfoReturnable<Boolean> callback) {
        Boolean ours = Teams.alliedByTeams((Entity) (Object) this, other);
        if (ours != null) {
            callback.setReturnValue(ours);
        }
    }

    /**
     * A driven body kicks up its run's dust by how fast it goes, not by its sprint flag
     * ({@code CharacterMovementComponent.kicksUpRunParticles}): the flag stays up against a wall and through a move
     * that holds the body still, and vanilla asks nothing else. Only the sprint term is replaced; water, lava,
     * crouching and being alive still decide as vanilla has them.
     */
    @ModifyExpressionValue(
            method = "canSpawnSprintParticle",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;isSprinting()Z"))
    private boolean entitystudio$runDustBySpeed(boolean sprinting) {
        MovementComponent mover = ESEntityRuntime.drivingMover((Entity) (Object) this);
        return mover instanceof CharacterMovementComponent legs ? legs.kicksUpRunParticles() : sprinting;
    }

    @Inject(method = "checkInsideBlocks", at = @At("TAIL"))
    private void entitystudio$absorbWhatTheBlocksDid(CallbackInfo callback) {
        Vec3 before = entitystudio$beforeBlocksTouched;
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
}
