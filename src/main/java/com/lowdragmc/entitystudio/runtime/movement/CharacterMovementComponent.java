package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.*;
import com.lowdragmc.entitystudio.core.movement.instant.ApplyVelocityEffect;
import com.lowdragmc.entitystudio.core.movement.instant.JumpImpulseEffect;
import com.lowdragmc.entitystudio.core.movement.instant.SetSprintingEffect;
import com.lowdragmc.entitystudio.core.movement.layered.MultiJumpMove;
import com.lowdragmc.entitystudio.core.movement.modes.ClimbingMode;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.ClimbingSettings;
import com.lowdragmc.entitystudio.core.movement.settings.FlightSettings;
import com.lowdragmc.entitystudio.core.movement.settings.StanceSettings;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.CommonHooks;
import org.joml.Vector3f;

/**
 * Something with legs, a floor and modes: the level a walking creature is.
 *
 * <p>Mover 2.0's {@code UCharacterMoverComponent}, its only subclass of the mover, and like it this adds no simulation
 * of its own. It contributes which modes exist, the questions that only make sense once there are legs
 * ({@link #canActorJump()}), and the presses gameplay makes rather than steers. The numbers live on the modes and in
 * {@link com.lowdragmc.entitystudio.core.movement.SharedSettings}; declaring them here as well once let a profile and
 * an inspector each believe they owned the walk speed.
 *
 * <p>Extending it is {@link #buildModes} and nothing else: a dragon that glides overrides that one method and adds its
 * mode to the table. No id budget, no central switch, no edits to this class; that is the difference from Unreal's
 * {@code MOVE_Custom}, and why Mover 2.0 is shaped this way.
 */
@ScriptClass(category = "es_movement")
public class CharacterMovementComponent extends MovementComponent implements CharacterMovementView {

    @Override
    public String type() {
        return "character_movement";
    }

    /**
     * Everything a vanilla player can do with its legs: walk, fall, swim, climb, fly and glide.
     *
     * <p>Override, call {@code super}, and add. Replacing an id is allowed too: a dragon can make {@code es:gliding}
     * mean something of its own without its callers knowing. A fresh instance per mover, not a shared singleton, so the
     * numbers on them are this creature's.
     *
     * <p>The rules between the modes are transitions, placed on the modes they may pull a body out of;
     * {@link MovementModes#character} says why where each one goes is the whole of vanilla's precedence. A subclass
     * that {@code put}s its own mode under {@code es:falling} keeps falling's rules, because they were added for the id,
     * not brought by the object.
     */
    @Override
    protected ModeTable buildModes(ModeTable table) {
        return MovementModes.character(table);
    }

    // ---- jump, which is the one thing gameplay presses rather than steers ----

    public void setJumpHeld(boolean held) {
        setIntentFlag(MoveFlags.JUMP, held);
    }

    /**
     * The sprint key: a sprint starts while it is held and the rules allow, and does not end when it comes up (see
     * {@code CharacterMoveBlock.sprinting}).
     */
    public void setSprintHeld(boolean held) {
        setIntentFlag(MoveFlags.SPRINT, held);
    }

    /**
     * Starts or stops the sprint itself, past the rules: vanilla's {@code Entity.setSprinting}, as a
     * {@link SetSprintingEffect} on this copy's next frame. What {@code Player.attack}'s sprinting hit does to a driven
     * body.
     */
    public boolean setSprinting(boolean sprinting) {
        return queueInstantEffect(SetSprintingEffect.of(sprinting));
    }

    public void setSneaking(boolean sneaking) {
        setIntentFlag(MoveFlags.SNEAK, sneaking);
    }

    /**
     * Whether this mover jumps when the jump goes down: Unreal's {@code bHandleJump}, on by default as there. Off for a
     * body whose jump something else decides, a hook of its own ({@link #addPreSimulationListener}) queueing whatever
     * jump it likes, as Unreal's example pawn does for its double jump.
     */
    @Configurable(name = "es.movement.handle_jump", tips = "es.movement.handle_jump.tips")
    protected boolean handleJump = true;

    /**
     * Jumps in the air before the body stands again: 0 is vanilla's none, 1 a double jump.
     *
     * <p>Not a field of Unreal's component but of its example pawn ({@code AnimatedMannyPawnExtended}'s double-jump
     * settings), whose {@code OnPreSimTick} queues a {@code FLayeredMove_MultiJump} on the press, having turned
     * {@code bHandleJump} off to do it. Built in here so a double jump is a number rather than a hook: above 0, the jump
     * from the ground is a {@link MultiJumpMove}'s, and so is every one after it until the body stands again. A body
     * that walks off an edge has its jumps in the air too, as the pawn's {@code CheckDoubleJumpTransfer} gives them
     * ({@link #onMovementModeChanged}).
     */
    @Configurable(name = "es.movement.air_jumps", tips = "es.movement.air_jumps.tips")
    @ConfigNumber(
            range = {0, 8},
            type = ConfigNumber.Type.INTEGER)
    protected int maximumInAirJumps;

    public boolean handlesJump() {
        return handleJump;
    }

    public void setHandleJump(boolean handle) {
        this.handleJump = handle;
    }

    public int maximumInAirJumps() {
        return maximumInAirJumps;
    }

    public void setMaximumInAirJumps(int jumps) {
        this.maximumInAirJumps = Math.max(0, jumps);
    }

    // ---- the dust a run kicks up ----

    /**
     * Whether running kicks up Minecraft's dust: the block particles vanilla scatters at the feet of a sprinting body
     * ({@code Entity.spawnSprintParticle}). Off, none at all.
     */
    @Configurable(name = "es.movement.run_particles", tips = "es.movement.run_particles.tips")
    protected boolean runParticles = true;

    /**
     * How fast the body has to go for the dust, as a share of its sprint speed (the walk speed times the sprint
     * multiplier, as its modifiers, its speed effects and the block under it leave it now). Vanilla asks only whether the body is sprinting, and a sprint is a held key with a push forward, into
     * a wall too, or through a move that holds the body where it stands. This asks how fast it is going: a dash a move
     * carries it on kicks the dust up, a walk does not.
     */
    @Configurable(name = "es.movement.run_particle_speed", tips = "es.movement.run_particle_speed.tips")
    @ConfigNumber(
            range = {0, 2},
            wheel = 0.05)
    protected float runParticleSpeed = 0.9f;

    public boolean runParticles() {
        return runParticles;
    }

    public void setRunParticles(boolean on) {
        this.runParticles = on;
    }

    public float runParticleSpeed() {
        return runParticleSpeed;
    }

    public void setRunParticleSpeed(float share) {
        this.runParticleSpeed = Math.max(0f, share);
    }

    /**
     * Whether the body kicks up its run's dust this tick: what {@code Entity.canSpawnSprintParticle} asks in place of
     * {@code isSprinting} for a body this mover drives (EntityMixin); vanilla's other conditions (water, lava,
     * crouching, dead) still apply. On whichever copy draws it, from the replicated velocity.
     */
    public boolean kicksUpRunParticles() {
        if (!runParticles) {
            return false;
        }
        // the sprint the body could do now: under its running modifiers, its speed effects and the block it is on, as
        // the walk moves it — a body under Swiftness does not raise dust walking, a slowed one does at its slower
        // sprint
        SharedSettings settings = preSimulationSettings();
        CharacterMovementSettings character = settings.characterMovement();
        if (character == null) {
            return false;
        }
        StanceSettings stances = settings.get(StanceSettings.TYPE);
        MoveEnv env = sampledEnv();
        float sprint = character.maxSpeed
                * (stances == null ? 1f : stances.sprintMultiplier)
                * env.blockSpeedFactor
                * Math.max(0f, env.speedFactor);
        float speed = horizontalSpeed();
        // a body standing still never kicks anything up, whatever the share says
        return speed > STILL_SPEED && speed >= runParticleSpeed * sprint;
    }

    /** Blocks a second below which a body is standing, not going. */
    private static final float STILL_SPEED = 0.05f;

    /**
     * Unreal's {@code CanActorJump}: {@code IsOnGround}, which is holding
     * {@link MoverTags#IS_ON_GROUND} exactly ({@code CharacterMoverComponent.cpp:96, 121}).
     */
    public boolean canActorJump() {
        return hasGameplayTag(MoverTags.IS_ON_GROUND, true);
    }

    /**
     * Jumps: Unreal's {@code Jump()}. Queues a {@link JumpImpulseEffect} at the jump speed, whatever the body is
     * standing on; whether it may is {@link #canActorJump}'s question.
     *
     * <p>The speed is the authored one as Minecraft would have the body jump: scaled by its jump strength and the block
     * it jumps from (honey halves it), with Jump Boost on top ({@link MoveEnv#jumpSpeed}, vanilla's
     * {@code getJumpPower}). A sprinting body is pushed along its facing as well, as vanilla's is
     * ({@link #sprintJumpPush}).
     *
     * <p>From a pre-simulation hook the jump is this tick's on every copy that runs it, which is where the jump handler
     * calls it from ({@link #onPreSimulationTick}).
     *
     * @return false for a mover with no character settings to take a jump speed from
     */
    public boolean jump() {
        var character = preSimulationSettings().characterMovement();
        if (character == null || !queueInstantEffect(JumpImpulseEffect.of(jumpSpeed(character)))) {
            return false;
        }
        sprintJumpPush();
        jumpedFromGround();
        return true;
    }

    /** The authored jump speed as this tick's world has it — see {@link #jump}. */
    private float jumpSpeed(CharacterMovementSettings character) {
        return env.jumpSpeed(character.jumpUpwardsSpeed);
    }

    /** Vanilla's 0.2 a tick, in blocks a second. */
    private static final float SPRINT_JUMP_PUSH = 4f;

    /**
     * The push a sprinting jump gets along the body's facing, after the jump's own effect: vanilla's
     * {@code LivingEntity.jumpFromGround} adds 0.2 a tick along {@code getYRot()}. From the state (the stance, the
     * facing, the up), so every copy that runs the jump pushes alike.
     */
    private void sprintJumpPush() {
        if (!isSprinting()) {
            return;
        }
        Vector3f along = Orientation.forward(state.yaw, 0f, new Vector3f()).mul(SPRINT_JUMP_PUSH);
        MovementUtils.localToWorld(state.up(new Vector3f()), along);
        queueInstantEffect(ApplyVelocityEffect.of(along.x, along.y, along.z).additive(true));
    }

    /**
     * What vanilla's {@code jumpFromGround} does besides the jump: NeoForge's {@code LivingJumpEvent}, on whichever
     * side runs the jump as vanilla posts it; and for a player the Jump statistic and the food it costs, 0.05, or 0.2
     * for a sprinting jump, the server's as vanilla's are (the client's stats and food are the server's to send). Once
     * per jump: not again when a correction replays the tick it was in.
     */
    private void jumpedFromGround() {
        if (env.resimulating || !(hostEntity() instanceof LivingEntity living)) {
            return;
        }
        CommonHooks.onLivingJump(living);
        if (living instanceof ServerPlayer player) {
            player.awardStat(Stats.JUMP);
            player.causeFoodExhaustion(isSprinting() ? 0.2f : 0.05f);
        }
    }

    /**
     * Unreal's {@code OnMoverPreSimulationTick} with {@code bHandleJump} set: the jump just went down and the body
     * stands on something, so it jumps. With {@link #maximumInAirJumps} above 0 that jump is a {@link MultiJumpMove}'s
     * instead, which then takes every press until the body stands again. Queued only from the ground, so a body out of
     * jumps in the air cannot buy more by pressing again.
     */
    @Override
    protected void onPreSimulationTick(MoveInput input) {
        if (!handleJump || !input.jumpJustPressed || !canActorJump()) {
            return;
        }
        if (maximumInAirJumps > 0) {
            var character = preSimulationSettings().characterMovement();
            if (character == null) {
                return;
            }
            MultiJumpMove running = state.layered.findActive(MultiJumpMove.class);
            if (running != null && !running.isFinished() && running.elapsed > Float.MIN_VALUE) {
                // standing, with one still running from the last time in the air: the tick after landing, before it
                // has seen the floor and ended. Left to it, this press would be that move's (nothing if it had no
                // jumps left, else a ground jump with no double jump after it). This press is a new jump's
                state.layered.cancel(running);
                running = null;
            }
            // one that has finished is as good as gone: this tick's solve drops it
            if (running == null || running.isFinished()) {
                queueLayeredMove(MultiJumpMove.of(maximumInAirJumps, jumpSpeed(character)));
                sprintJumpPush();
                jumpedFromGround();
            }
            return;
        }
        jump();
    }

    /**
     * Walked off an edge: the jumps in the air are there to use, as they are after a jump. Unreal's example pawn queues
     * its double jump on the switch from walking to falling for this ({@code AnimatedMannyPawnExtended},
     * {@code CheckDoubleJumpTransfer}). The move's first slice is not on a floor, so it makes no jump of its own there,
     * only the ones in the air.
     */
    @Override
    protected void onMovementModeChanged(String previous, String next) {
        if (!handleJump || maximumInAirJumps <= 0) {
            return;
        }
        var from = modes().get(previous);
        var to = modes().get(next);
        if (from == null
                || !from.hasGameplayTag(MoverTags.IS_ON_GROUND, true)
                || to == null
                || !to.hasGameplayTag(MoverTags.IS_FALLING, true)
                || state.layered.findActive(MultiJumpMove.class) != null) {
            return;
        }
        var character = preSimulationSettings().characterMovement();
        if (character != null) {
            queueLayeredMove(MultiJumpMove.of(maximumInAirJumps, jumpSpeed(character)));
        }
    }

    /**
     * What a thing with legs is doing with them, read off the state the solver wrote. The mode first: a body on a wing
     * is shaped by it whatever its legs say. Then the legs: the swimming stroke, then prone before crouch, the order
     * {@code CharacterMoveBlock.observeInput} applies the speed multipliers in. Not the swimming mode: a body wading or
     * treading water stands, as vanilla's does until it swims ({@code CharacterMoveBlock.swimming}). The legs already
     * hold what there is room for ({@code StanceRoom}); {@code MovementComponent} still asks before it grows the box.
     */
    @Override
    protected Stance requestedStance() {
        // the mode's tags and the legs, not every tag the body holds: this is the pose it is drawn in, and a tag added
        // from outside (one copy's, not rolled back) must not change it on one copy alone. The box is the body shape's
        // row, chosen from the simulation's tags too
        var mode = modes().get(state.modeId);
        if (mode != null && mode.hasGameplayTag(MoverTags.IS_GLIDING, true)) {
            return Stance.GLIDING;
        }
        var legs = state.peek(CharacterMoveBlock.TYPE);
        if (legs != null) {
            if (legs.swimming) {
                return Stance.SWIMMING;
            }
            if (legs.prone) {
                return Stance.PRONE;
            }
            if (legs.crouching) {
                return Stance.CROUCHING;
            }
        }
        return Stance.STANDING;
    }

    // ---- CharacterMovementView: the questions only a thing with legs has ----

    /**
     * Whether the body's feet are on something walkable — the contact itself, whatever the mode: true too while it
     * swims or climbs with a floor under it, which is what stops a graph playing a swim cycle over planted feet. Is
     * On Ground asks the mode instead.
     *
     * @implNote {@code peek} rather than {@code block}, so asking does not allocate the block on a mover that never
     * touched the ground. Unreal's nearest is the Character Movement Component's {@code IsMovingOnGround}; its Mover
     * asks the tag ({@link #isOnGround}), as Is On Ground does here.
     */
    @Override
    @ScriptCallable(
            pure = true,
            threadSafe = true,
            keywords = {"feet on ground", "is moving on ground", "contact"})
    public boolean isGrounded() {
        var legs = state.peek(CharacterMoveBlock.TYPE);
        return legs != null && legs.grounded;
    }

    /**
     * Whether the body's mode puts it on the ground: walking, or anything else that gives the body the on-ground tag.
     *
     * @implNote Unreal's {@code IsOnGround}: {@link MoverTags#IS_ON_GROUND} exactly
     * ({@code CharacterMoverComponent.cpp:94-97}).
     */
    @ScriptCallable(pure = true, threadSafe = true, keywords = "on ground")
    public boolean isOnGround() {
        return hasGameplayTag(MoverTags.IS_ON_GROUND, true);
    }

    /**
     * Whether the body's mode has it in the air: falling, flying and gliding alike, or anything else that gives the
     * body the in-air tag.
     *
     * @implNote Unreal's {@code IsAirborne}: {@link MoverTags#IS_IN_AIR} exactly
     * ({@code CharacterMoverComponent.cpp:89-92}).
     */
    @ScriptCallable(
            pure = true,
            threadSafe = true,
            keywords = {"in air", "airborne"})
    public boolean isAirborne() {
        return hasGameplayTag(MoverTags.IS_IN_AIR, true);
    }

    /**
     * Whether the body is falling: its mode, or anything else that gives the body the falling tag, says so.
     *
     * @implNote Unreal's {@code IsFalling}: {@link MoverTags#IS_FALLING} exactly
     * ({@code CharacterMoverComponent.cpp:86}).
     */
    @Override
    @ScriptCallable(pure = true, threadSafe = true)
    public boolean isFalling() {
        return hasGameplayTag(MoverTags.IS_FALLING, true);
    }

    /**
     * Whether the body is swimming.
     *
     * @implNote Unreal's {@code IsSwimming}: {@link MoverTags#IS_SWIMMING}, exactly.
     */
    @Override
    @ScriptCallable(pure = true, threadSafe = true)
    public boolean isSwimming() {
        return hasGameplayTag(MoverTags.IS_SWIMMING, true);
    }

    /**
     * Whether the body is flying.
     *
     * @implNote Unreal's {@code IsFlying}: {@link MoverTags#IS_FLYING}, exactly.
     */
    @Override
    @ScriptCallable(pure = true, threadSafe = true)
    public boolean isFlying() {
        return hasGameplayTag(MoverTags.IS_FLYING, true);
    }

    /**
     * Whether the body is gliding on a wing.
     *
     * @implNote {@link MoverTags#IS_GLIDING}, exactly — ours, as the mode is.
     */
    @Override
    @ScriptCallable(pure = true, threadSafe = true, keywords = "elytra")
    public boolean isGliding() {
        return hasGameplayTag(MoverTags.IS_GLIDING, true);
    }

    /**
     * Whether the body is climbing — its mode says so, whatever the mode is called; standing in a ladder with no
     * climbing mode is not climbing it.
     *
     * @implNote {@link MoverTags#IS_CLIMBING}, exactly; asked of the tags, not {@code MoveEnv.climbable}, so a mover
     * whose table replaces {@code es:climbing} with its own mode carrying the tag still answers yes.
     */
    @Override
    @ScriptCallable(pure = true, threadSafe = true, keywords = "ladder")
    public boolean isClimbing() {
        return hasGameplayTag(MoverTags.IS_CLIMBING, true);
    }

    /**
     * Whether the body is crouching: what the legs' stance is on every copy, the watchers' included.
     *
     * @implNote Unreal's {@code IsCrouching}: {@link MoverTags#IS_CROUCHING}, exactly, read from the state the solver
     * wrote, not the intent accumulator, which would answer on the copy being steered and "no" on every other client:
     * the copies that need to animate it.
     */
    @Override
    @ScriptCallable(pure = true, threadSafe = true, keywords = "sneaking")
    public boolean isCrouching() {
        return hasGameplayTag(MoverTags.IS_CROUCHING, true);
    }

    /**
     * Whether the body is sprinting — only while something is asking it to move: a sprint key held standing still is
     * not a sprint, and a graph that took the key would blend a run over a body at zero speed.
     */
    @Override
    @ScriptCallable(pure = true, threadSafe = true, keywords = "running")
    public boolean isSprinting() {
        var legs = state.peek(CharacterMoveBlock.TYPE);
        return legs != null && legs.sprinting;
    }

    /**
     * What the last look for the floor found, copied into {@code out}: Unreal's {@code TryGetFloorCheckHitResult},
     * which reads the same thing off the same blackboard.
     *
     * <p>Not the same question as {@link #isGrounded()}: that is replicated state, answered on every copy; this is what
     * the simulation on this copy last found, and a proxy, which does not simulate, has never looked. It is also
     * forgotten on a correction, as the whole blackboard is, until the replay walks again.
     *
     * @return whether there was one: false in the air, in water, on a ladder, straight after a teleport, and wherever
     *     nothing has simulated
     */
    public boolean tryGetFloorCheckHitResult(FloorCheckResult out) {
        var found = simBlackboard().tryGet(CommonBlackboard.LAST_FLOOR_RESULT, FloorCheckResult.class);
        if (found == null) {
            return false;
        }
        out.copyFrom(found);
        return true;
    }

    /**
     * World space. The legs keep it in the body's own frame, where the modes write it (doc 43), so on a body turned onto
     * a wall it is turned out of that frame here, or a graph would read the world's up off a wall. The body's up before
     * it has ever simulated.
     */
    @Override
    public Vector3f groundNormal(Vector3f dest) {
        var legs = state.peek(CharacterMoveBlock.TYPE);
        if (legs == null) {
            dest.set(0f, 1f, 0f);
        } else {
            dest.set(legs.groundNormal);
        }
        // a body nothing has turned has the world's frame: nothing to turn, and nothing allocated
        return state.gravity.hasUp() || state.gravity.hasGravity()
                ? MovementUtils.localToWorld(upDirection(new Vector3f()), dest)
                : dest;
    }

    /**
     * Which way the floor under the body faces, world space, one block long — zero while it is not on the ground.
     * Slopes are not measured: on the ground it is always the body's up — the world's, or a wall's for a body turned
     * onto one.
     *
     * @implNote Unreal's floor result's {@code ImpactNormal}. The legs record only a height
     * ({@code CharacterMoveBlock.land}): a block's top is flat, and a rigid body's surface normal is not looked up.
     */
    @ScriptCallable(
            pure = true,
            threadSafe = true,
            keywords = {"floor normal", "slope"})
    public Vector3f getGroundNormal() {
        return groundNormal(new Vector3f());
    }

    // ---- what it tells navigation ----

    /** A tick, in seconds: the falling mode integrates a jump tick by tick. */
    private static final float TICK = 0.05f;
    /** A climb's speeds, for a climbing mode that is not a {@link ClimbingMode} to ask. */
    private static final float CLIMB_UP = 2.4f;

    private static final float CLIMB_DOWN = 3f;

    /**
     * From its own settings and modes: the walking speed; the jump its falling mode makes of its jump speed, as the
     * body's jump strength and Jump Boost make it; swimming and the climb out of water with its swimming mode; a
     * ladder's speeds with its climbing mode; flying with its flying mode. The settings as the running modifiers leave
     * them, as Unreal's navigation reads the shared settings its modifiers change in place — a slow, a body's
     * {@code es:move_speed} and {@code es:jump_height_scale} among them.
     */
    @Override
    public MovementForNavigation movementForNavigation() {
        Entity entity = hostEntity();
        SharedSettings settings = preSimulationSettings();
        CharacterMovementSettings character = settings.characterMovement();
        if (entity == null || character == null) {
            return super.movementForNavigation();
        }
        MoveEnv env = new MoveEnv();
        MoveEnvSampler.sample(entity, env, settings);
        float jump = character.jumpUpwardsSpeed <= 0f
                ? 0f
                : jumpApex(plannedJumpSpeed(entity, character.jumpUpwardsSpeed), env.gravity);
        SwimmingSettings water = settings.get(SwimmingSettings.TYPE);
        boolean swims = water != null && findMode(character.swimmingMovementMode) != null;
        float climbUp = 0f;
        float climbDown = 0f;
        MovementMode climbing = findMode(MovementModes.CLIMBING);
        ClimbingSettings ladder = settings.get(ClimbingSettings.TYPE);
        if (climbing instanceof ClimbingMode && ladder != null) {
            // what a held climb assigns, less the tick of gravity the climb then loses — vanilla's 0.2 a tick less 0.08
            climbUp = Math.max(0.1f, ladder.climbUpSpeed - env.gravity * TICK);
            climbDown = ladder.slideSpeed;
        } else if (climbing != null) {
            climbUp = CLIMB_UP;
            climbDown = CLIMB_DOWN;
        }
        FlightSettings flight = settings.get(FlightSettings.TYPE);
        float fly = flight != null && findMode(MovementModes.FLYING) != null ? flight.flySpeed : 0f;
        return new MovementForNavigation(
                character.maxSpeed,
                jump,
                swims ? water.swimSpeed : 0f,
                swims ? climbOutHeight(water.outOfWaterSpeed, env.gravity) : MovementForNavigation.NO_CLIMB_OUT,
                climbUp,
                climbDown,
                fly);
    }

    /**
     * {@code speed} as the body's jump strength and Jump Boost make it ({@link MoveEnv#jumpSpeed}), and not the block
     * it stands on now: a route is jumped from wherever it climbs, and planned from honey it would climb nothing.
     */
    private static float plannedJumpSpeed(Entity entity, float speed) {
        if (!(entity instanceof LivingEntity living)) {
            return speed;
        }
        MoveEnv body = new MoveEnv();
        MoveEnvSampler.sampleJumpPower(living, body);
        return body.jumpSpeed(speed);
    }

    /**
     * How high a jump at {@code speed} blocks a second rises under {@code gravity}, integrated as {@code FallingMode}
     * does it: the take-off tick rises by the whole speed, and gravity comes off each tick after. 8.4 under 32 is
     * 0.42 + 0.34 + … + 0.02 = 1.32 — vanilla's 0.42 a tick, with no air drag. Nothing, for a body nothing pulls down:
     * a jump of it lands nowhere.
     */
    static float jumpApex(float speed, float gravity) {
        return gravity <= 0f ? 0f : JumpHeights.apex(speed * TICK, gravity * TICK * TICK, 1f);
    }

    /**
     * The multiple of a take-off {@code speed} that rises {@code heightScale} times as high under {@code gravity},
     * integrated as {@link #jumpApex} is — what a body's {@code es:jump_height_scale} gives its jump speed.
     */
    public static float jumpSpeedScale(float heightScale, float speed, float gravity) {
        return JumpHeights.speedScaleFor(heightScale, speed * TICK, gravity * TICK * TICK, 1f);
    }

    /**
     * How high over the water's top its climb out lifts its feet ({@code SwimmingMode.climbOut}): up the bank's face
     * to the top, then on up at {@code outOfWaterSpeed} as the falling mode carries it out, gravity taken off first.
     * 0.42 at 6 under 32. None for a mover that does not climb out, or a body nothing pulls down.
     */
    static float climbOutHeight(float outOfWaterSpeed, float gravity) {
        if (outOfWaterSpeed <= 0f || gravity <= 0f) {
            return MovementForNavigation.NO_CLIMB_OUT;
        }
        float rise = 0f;
        float velocity = outOfWaterSpeed;
        while ((velocity -= gravity * TICK) > 0f) {
            rise += velocity * TICK;
        }
        return rise;
    }
}
