package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.montage.MontageAssets;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphAssets;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.warp.MotionWarping;
import com.lowdragmc.entitystudio.core.warp.RootMotionProcessor;
import com.lowdragmc.entitystudio.core.warp.WarpTargetSet;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * What the world looked like at the start of a tick — the only way world state reaches the solver.
 *
 * <p>Sampled once, up front, by the layer that has a {@code Level} to ask. The solver never queries anything: the same
 * snapshot and input give the same result, which makes a replay a replay rather than a re-simulation against a world
 * that has moved on. Mutable and reused, as {@link MoveInput} is: one per entity per tick is a lot of garbage at a
 * thousand entities.
 *
 * <p>Facts, not policy: what to do about them belongs to a mode or a {@link MoveTransition}. "There is a ladder here"
 * lives here; "a ladder means climb" is a rule on the table.
 */
public final class MoveEnv {

    /** Vanilla's gravity, blocks/s². 0.08 per tick squared. */
    public static final float VANILLA_GRAVITY = 0.08f * 20f * 20f;

    /** Downward acceleration, blocks/s². Positive. Comes from the entity's own gravity attribute. */
    public float gravity = VANILLA_GRAVITY;

    /**
     * Downward acceleration while already moving downward, blocks/s². Slow falling.
     *
     * <p>A second number rather than a flag on {@link #gravity}, vanilla's shape: {@code LivingEntity.travel} takes
     * {@code d0 = getGravity()}, then {@code if (falling && hasEffect(SLOW_FALLING)) d0 = min(d0, 0.01)} — a cap only
     * on the way down, so a jump still rises at full speed and the descent after is the slow one. Equal to
     * {@link #gravity} unless something lowers it, so a mode that never heard of the effect gets it right by asking
     * {@link #gravityFor(float)}.
     */
    public float descentGravity = VANILLA_GRAVITY;

    /**
     * The body's up, this step — Unreal's {@code GetUpDirection}: the state's override, or away from
     * {@link #gravityAcceleration}, or the world's up. Never zero. Resolved by the solver at the top of every step
     * ({@link #resolveGravity}), so a mode reads it rather than working it out.
     */
    public final Vector3f up = new Vector3f(0f, 1f, 0f);

    /**
     * Gravity, this step, blocks/s², world space — Unreal's {@code GetGravityAcceleration}: the state's override, zero
     * included, or {@link #gravity} pointing down. Resolved with {@link #up}.
     */
    public final Vector3f gravityAcceleration = new Vector3f(0f, -VANILLA_GRAVITY, 0f);

    /** Resolves {@link #up} and {@link #gravityAcceleration} from what the state overrides. */
    public void resolveGravity(GravityOverrides overrides) {
        overrides.gravityAcceleration(gravity, gravityAcceleration);
        overrides.upDirection(up);
        overridden = overrides.hasGravity() || overrides.hasUp();
        // how hard it pulls along -up: Unreal's `VelocityWithGravity · Up` — a gravity that is not
        // along -up keeps only its part along it, which is Unreal's falling mode exactly
        pull = -gravityAcceleration.dot(up);
        // slow falling caps the descent at whatever the world said, and only when it said so
        descentPull = descentGravity < gravity ? Math.min(pull, descentGravity) : pull;
    }

    /**
     * Whether the state overrode gravity or up when this was last resolved. Until something does,
     * {@link #gravityFor} answers from {@link #gravity} and {@link #descentGravity} directly, which is also what a mode
     * handed an environment by hand, with no solver to resolve it, gets.
     */
    private boolean overridden;
    /** {@link #gravity} along -{@link #up}, resolved — see {@link #gravityFor}. */
    private float pull = VANILLA_GRAVITY;
    /** {@link #descentGravity}'s counterpart. */
    private float descentPull = VANILLA_GRAVITY;

    /** Horizontal drag of what the mover stands on, as vanilla's 0..1 slipperiness: 0.6 ordinary ground, 0.98 ice. */
    public float groundFriction = 0.6f;

    /**
     * The chunk under the body has arrived on this side. Until it has, the mover holds the body where it is, neither
     * falling nor moving: the wait {@code LocalPlayer.tick} means a player to have, which never happens there as a
     * client answers every chunk loaded. Run on the empty world in its place (a teleport ahead of the chunks), the body
     * sank into the ground arriving under it, or fell out of the world. True where nothing can look (a test with no
     * world).
     */
    public boolean groundLoaded = true;

    /** How high the mover may step without jumping. Zero for things that cannot climb a slab. */
    public float stepHeight;

    /** Depth of the fluid the mover is in, in blocks; 0 when dry. */
    public float fluidHeight;

    /**
     * For a body out of the fluid: how far below its feet the surface of a fluid under it lies, in blocks, looked for
     * within {@link #FLUID_BELOW_REACH}; infinite when there is none that near, and while in a fluid. What lets a
     * swimmer bobbing out of the water stay a swimmer (see {@link #immersionDepth}).
     */
    public float fluidBelow = Float.POSITIVE_INFINITY;

    /** How far under a body out of the fluid {@link #fluidBelow} looks, blocks. */
    public static final float FLUID_BELOW_REACH = 1f;

    /** True when the fluid is lava rather than water — they have different drag in vanilla. */
    public boolean inLava;

    /** True when the mover is against something climbable (ladder, vine, scaffolding). */
    public boolean climbable;

    /**
     * True when the climbable the mover is inside is a scaffold. Beside {@link #climbable} because vanilla treats the
     * two differently: {@code handleOnClimbable} holds a crouching body still on a ladder or vine and lets it descend
     * on scaffolding ({@code d2 < 0 && !getInBlockState().isScaffolding(this) && isSuppressingSlidingDownLadder()}),
     * which is why people build with scaffolding.
     */
    public boolean scaffolding;

    /**
     * The world says this body is allowed to fly under its own power — a creative or spectator player's
     * {@code Abilities.mayfly}.
     *
     * <p>Permission, not state. Sampling {@code Abilities.flying} instead made vanilla's double tap on jump the
     * authority: a mover that had never heard of flight flew anyway, and a dragon's author could not refuse creative
     * flight. The toggle is an action ({@link MoveFlags#TOGGLE_FLY}) and the answer is state
     * ({@code CharacterMoveBlock.flying}); whether the game mode allows it stays vanilla's, which replicates and saves
     * it.
     *
     * <p>False for anything that is not a player, so a mob or a {@code StudioEntity} never enters {@code es:flying}; a
     * creature that flies does it with a mode of its own.
     */
    public boolean mayFly;

    /**
     * The world lets this body open a wing: it wears one that can fly ({@code canElytraFly} on the chest slot) and
     * rides nothing, which vanilla asks both to open one and to keep it open.
     *
     * <p>Permission, not state, as {@link #mayFly} is. Whether the body glides is {@code CharacterMoveBlock.gliding},
     * opened and kept by the simulation from the request; vanilla's fall-flying flag is written from it. Sampling the
     * flag instead had the client and the server set it at different frames of the same body.
     */
    public boolean mayGlide;

    /**
     * The world says this body's eyes are under water — vanilla's {@code isUnderWater()}, which its
     * sprint rules ask: a sprint may start under water and ends where the body surfaces.
     */
    public boolean underWater;

    /**
     * The world says this body is using an item — eating, drawing a bow, raising a shield — which
     * vanilla will not start a sprint through ({@code LocalPlayer.canStartSprinting}).
     */
    public boolean usingItem;

    /** The world says this body is blinded, which vanilla will not start a sprint through either. */
    public boolean blind;

    /**
     * The world says this body has the food to sprint — vanilla's
     * {@code hasEnoughFoodToStartSprinting}: more than three drumsticks, or creative. True for
     * anything that is not a player, which vanilla never asks.
     */
    public boolean fedEnoughToSprint = true;

    /** True while something is holding the body up regardless of gravity — levitation. */
    public boolean levitating;

    /**
     * The vertical speed {@link #levitating} pulls toward, blocks/s. Signed; negative sinks.
     *
     * <p>A value beside a flag rather than a sentinel, because every speed is legal (as {@link MoveFlags#LOOK} is a bit
     * rather than an impossible angle). Vanilla's is {@code 0.05 × (amplifier + 1)} per tick, and amplifier 255 wraps
     * to a strong downward pull, a real potion and the reason this is not an unsigned magnitude.
     */
    public float levitationSpeed;

    /**
     * Multiplier the body's own movement-speed attribute applies. 1 is unmodified.
     *
     * <p>Where Swiftness, Slowness, soul speed and a mob's speed modifier land. A ratio against the entity's own base
     * value rather than the raw attribute, so one number works for a player (base 0.1) and a zombie (base 0.23)
     * without the authored walk speed meaning something different for each. (The raw attribute it replaced was read
     * by nothing, so potions did nothing to a body a mover drove.)
     */
    public float speedFactor = 1f;

    /**
     * Multiplier the world applies to horizontal speed (soul sand, honey, a mod's block) — vanilla's
     * {@code getBlockSpeedFactor}: the block the feet are in, else the one under them, with Soul Speed's movement
     * efficiency taking it back toward 1. 1 is neutral.
     */
    public float blockSpeedFactor = 1f;

    /**
     * Multiplier on the jump's speed: the body's jump-strength attribute against its own base, times the block's jump
     * factor (honey's half) — vanilla's {@code getJumpPower}, less the Jump Boost, which it adds ({@link #jumpBoost}).
     * 1 is neutral. A ratio for the reason {@link #speedFactor} is one.
     */
    public float jumpFactor = 1f;

    /** What Jump Boost adds to the jump's speed, blocks/s — vanilla's {@code getJumpBoostPower}, a tick's worth × 20. */
    public float jumpBoost;

    /** The speed a jump authored at {@code speed} leaves the ground at here — {@code getJumpPower}'s shape. */
    public float jumpSpeed(float speed) {
        return speed * jumpFactor + jumpBoost;
    }

    /**
     * Multiplier on how fast this body swims, from effects and attributes. 1 is neutral.
     *
     * <p>Dolphin's grace and the water-movement-efficiency attribute, which in vanilla lower the water's drag, and a
     * lower drag on an exponential approach is a higher terminal speed. {@code SwimmingMode} models the fluid as an
     * approach to a target speed rather than vanilla's drag chain, so the honest translation is a factor on the
     * target ({@code MoveEnvSampler.sampleSwimFactor} converts).
     */
    public float swimSpeedFactor = 1f;

    /**
     * Where a montage-driven move finds its montage and clips — see
     * {@link com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove}.
     *
     * <p>Not world state: set by the component that owns this env, carried across {@link #copyFrom} and left alone by
     * {@link #reset()}, so a replayed tick resolves the same asset the recorded one did.
     */
    @Nullable
    public MontageAssets assets;

    /**
     * What this body's mesh is actually playing, or null where nothing on the tree plays montages — Unreal's
     * {@code MoverComp->GetPrimaryVisualComponent()->GetAnimInstance()}. Beside {@link #assets} because one is the
     * library an asset is resolved from, the other the runtime playing it.
     *
     * <p>Nothing that decides where a body goes may read this, and nothing does. {@code MontageRootMotionMove} used to,
     * as Unreal's game-thread variant does every tick, and that was a reported bug: a client advances its montages on
     * the frame and a server on the tick, so the two copies answered differently and one ran a tick of root motion
     * the other did not. The simulation owns that clock now (see that class, and {@link #resimulating}, the failed
     * attempt to paper over it). It stays because a query node may want to know what is playing, and the constraint
     * is worth stating where it would be broken.
     *
     * <p>Not world state, on the same terms as {@link #assets}.
     */
    @Nullable
    public MontagePlayer montages;

    /**
     * Where an authored movement graph is resolved from — see
     * {@link com.lowdragmc.entitystudio.core.movement.graph.MoveGraphAssets}. On the same terms as {@link #assets}, so
     * a replayed tick compiles against the same graph. A graph-authored layered move travels as a reference (for the
     * reason {@code CompiledMoveGraph.ref} gives), and this turns it back into something runnable.
     */
    @Nullable
    public MoveGraphAssets moveGraphs;

    /**
     * Where another entity is — see {@link EntityLocator}. Beside {@link #assets} and on the same
     * terms: set by the component that owns this env, carried by {@link #copyFrom}, left alone by
     * {@link #reset()}.
     */
    @Nullable
    public EntityLocator entities;

    /**
     * Which stance the body has room for — see {@link StanceRoom}. On the same terms as {@link #entities}. Null where
     * nothing can look (a test with no world): every stance fits.
     */
    @Nullable
    public StanceRoom stanceRoom;

    /**
     * Told of every change of mode, as it happens inside the tick — Unreal's {@code OnMovementModeChanged}, broadcast
     * by its state machine as it advances. Set by the component that owns this env and left alone by {@link #reset()}.
     *
     * <p>Not carried by {@link #copyFrom}: a copy is a prediction's, and a mode it only predicted the body into is no
     * change of the body's.
     */
    @Nullable
    public ModeChangeListener modeChanged;

    /** See {@link #modeChanged}. */
    @FunctionalInterface
    public interface ModeChangeListener {
        void changed(String previous, String next);
    }

    /**
     * Told of every transition that fires, as it does inside the tick and before the mode it names is entered —
     * Unreal's {@code OnMovementTransitionTriggered}. On the same terms as {@link #modeChanged}: set by the owning
     * component, left alone by {@link #reset()}, not carried by {@link #copyFrom}.
     */
    @Nullable
    public TransitionListener transitionTriggered;

    /** See {@link #transitionTriggered}. */
    @FunctionalInterface
    public interface TransitionListener {
        void triggered(MoveTransition transition, String from, String to);
    }

    /**
     * What tags the body holds — asked by what the simulation does by tag: a root motion move keeping gravity in a
     * mode that says so, falling not landing while landing is disabled. The solver binds its mode table as each step
     * begins; the component hands in the tags added from outside. Carried by {@link #copyFrom}, so a prediction asks
     * the same questions.
     */
    public final StateTags tags = new StateTags();

    /**
     * True while ticks that have already been simulated are being re-run — Unreal's
     * {@code FMoverTimeStep::bIsResimulating}.
     *
     * <p>A move must not read anything outside the state it rolls back, and this flag is the evidence. It was added to
     * gate one such read ({@code MontageRootMotionMove} asking the mesh whether its montage was still playing), since
     * a replay must not answer for the present. That was not enough: gated, the replay took a different branch from
     * the run it reproduced and travelled a tick the original never had — the same divergence, opposite sign. The
     * move now keeps its clock in its own replicated state. The flag stays as a fact an authored graph may want, and
     * a move that needs it to be correct is already reading something it should not.
     *
     * <p>Here rather than on {@link MoveInput}: an input is recorded and replayed verbatim, so a flag there would
     * describe the original run for ever.
     */
    public boolean resimulating;

    /**
     * How far what this body stands on has moved it this tick, blocks — Unreal's
     * {@code UBasedMovementUtils::ApplyMovementBaseChange}, as the one displacement the solver needs from it.
     *
     * <p>A displacement measured, not a velocity sampled: the difference between where {@code MoveState}'s
     * base-relative location puts the body against the platform's last captured transform and against its transform
     * now. So a turning platform swings its rider round the same arc; the velocity this replaced carried a rider in a
     * straight line off the side of a rotating boat.
     *
     * <p>Per tick, not per second, and spent by the solver exactly once however the tick is sliced: a slice's dt is all
     * the time left, so slices sum to more than the tick, and anything scaled by one is over-applied on exactly the
     * ticks something interesting happened.
     *
     * <p>Swept on its own before the modes run, as Unreal moves a based body: a rider carried into a wall is scraped
     * off rather than placed inside it, and what a mode sweeps and reads back as its own movement is only its own.
     *
     * <p>Not the body's velocity while it is carried: a rider's velocity is the speed it walks across the deck, and
     * being carried leaves it alone, as Unreal's based movement does ("keep same velocity"). What the body takes with
     * it when it leaves is {@link #baseVelocity}.
     */
    public final Vector3f baseCarry = new Vector3f();

    /**
     * How fast what the body stands on is carrying it, blocks per second, world space — Unreal's
     * {@code GetMovementBaseVelocityAtPoint} at the body, or {@link #baseCarry} over the tick for a base kind that
     * cannot say.
     *
     * <p>What a body leaving the platform keeps: a jump off it adds this, as all three of Unreal's jumps do (the
     * instant jump effect, the jump layered move, the multi-jump move), and so does walking off its edge, "so we carry
     * momentum". Zero while nothing carries the body. Bases are not rewound, so a replay gets the base's velocity now,
     * or the last one lived through.
     */
    public final Vector3f baseVelocity = new Vector3f();

    /**
     * How far the platform has turned this tick about the body's up, degrees — the twist of its turn, so a deck
     * that only tips turns nobody. Zero when nothing is turning this body.
     *
     * <p>Applied to the body's facing only: Unreal turns the component and keeps the world velocity. Its
     * {@code bIgnoreBaseRotation} suppresses this and leaves {@link #baseCarry} alone, the honest division: a rider
     * that does not turn with a carousel is still carried around it.
     */
    public float baseCarryYaw;

    /**
     * This mover's blackboard — Unreal's {@code SimBlackboard}, which its modes are handed every tick. Here because
     * the environment is what every mode, move and rule is already given; {@link MoverBlackboard} says what may go on
     * it.
     *
     * <p>Outlives the tick, so neither {@link #reset()} nor {@link #copyFrom} touches it: a copy (a prediction's) has a
     * board of its own and cannot write into the live mover's.
     */
    public final MoverBlackboard blackboard = new MoverBlackboard();

    /**
     * This mover's rollback blackboard — Unreal's {@code URollbackBlackboard}, handed to its modes through the
     * simulation context. See {@link RollbackBlackboard}.
     *
     * <p>Unlike {@link #blackboard}, shared by {@link #copyFrom}: a prediction reads the live mover's values and writes
     * into the board's own prediction slots, which the board throws away when the prediction ends — Unreal's
     * prediction wrapper over the same board.
     */
    public RollbackBlackboard rollbackBlackboard = CommonBlackboard.newRollbackBlackboard();

    /**
     * Where the body's feet are at the start of the tick, world blocks: what a warp that has to know how far the target
     * is reads. On a replay it is the position the replay has reached, which is the right one — see
     * {@code ReplayBackend}.
     */
    public final Vector3d position = new Vector3d();

    /**
     * The body's warp targets, resolved to world transforms for this tick — what a montage's root motion is warped
     * toward (doc 34). Like {@link #assets}: set by the component that owns this env from its
     * {@code MotionWarpingComponent}, carried across {@link #copyFrom}, left alone by {@link #reset()}. Empty for a
     * body with none.
     */
    public final WarpTargetSet warpTargets = new WarpTargetSet();

    /**
     * The skeleton the body's montages play on, for a warp point that is a bone; null where the
     * body has none, in which case such a window degrades to the root itself. Set with
     * {@link #assets}.
     */
    @Nullable
    public Skeleton skeleton;

    /**
     * What answers a script root motion window ({@code es:script_root_motion}); null where no
     * script runs — a server with no graph, a test. Set with {@link #assets}.
     */
    @Nullable
    public RootMotionProcessor rootMotionScripts;

    /**
     * Who hears a warp window begin, update and end — {@code WarpEvents} in a world, null in a test or wherever no
     * script can run.
     *
     * <p>Here rather than on the move. The move is created inside {@code solve} ({@code applyMontageRequest}), after
     * the env was sampled, so a listener installed by walking the mover's moves arrived a tick late and a window
     * opening on the montage's first tick (every lunge whose warp window starts at 0) raised its begin into nothing.
     * The move would also lose it on every rollback, since {@code copy()} does not carry it.
     */
    @Nullable
    public MotionWarping.Listener warpListener;

    public void reset() {
        baseCarry.zero();
        baseVelocity.zero();
        baseCarryYaw = 0f;
        gravity = VANILLA_GRAVITY;
        descentGravity = VANILLA_GRAVITY;
        up.set(0f, 1f, 0f);
        gravityAcceleration.set(0f, -VANILLA_GRAVITY, 0f);
        overridden = false;
        pull = VANILLA_GRAVITY;
        descentPull = VANILLA_GRAVITY;
        groundFriction = 0.6f;
        groundLoaded = true;
        stepHeight = 0f;
        fluidHeight = 0f;
        fluidBelow = Float.POSITIVE_INFINITY;
        inLava = false;
        climbable = false;
        scaffolding = false;
        mayFly = false;
        mayGlide = false;
        underWater = false;
        usingItem = false;
        blind = false;
        fedEnoughToSprint = true;
        levitating = false;
        levitationSpeed = 0f;
        speedFactor = 1f;
        blockSpeedFactor = 1f;
        jumpFactor = 1f;
        jumpBoost = 0f;
        swimSpeedFactor = 1f;
    }

    public boolean inFluid() {
        return fluidHeight > 0f;
    }

    /**
     * How deep in a fluid the body is, in blocks: {@link #fluidHeight} in it, and below zero out of it, by how far its
     * feet are above the surface under it ({@link #fluidBelow}). Unreal's immersion depth, measured from the feet.
     */
    public float immersionDepth() {
        return inFluid() ? fluidHeight : -fluidBelow;
    }

    /**
     * The gravity that applies to a body currently moving at {@code velocityY}. Every mode that pulls a body down asks
     * this rather than reading {@link #gravity}, so slow falling reaches a mode written before the effect existed.
     * Vanilla's own test is {@code getDeltaMovement().y <= 0}, evaluated once at the top of {@code travel}.
     *
     * <p>Along the body's up (doc 43): {@code velocityY} is the body's vertical, since a mode runs in the body's frame,
     * and the answer is how hard its gravity pulls along -up, overridden or not.
     */
    public float gravityFor(float velocityY) {
        if (!overridden) {
            return velocityY <= 0f ? descentGravity : gravity;
        }
        return velocityY <= 0f ? descentPull : pull;
    }

    public void copyFrom(MoveEnv other) {
        baseCarry.set(other.baseCarry);
        baseVelocity.set(other.baseVelocity);
        baseCarryYaw = other.baseCarryYaw;
        tags.copyFrom(other.tags);
        assets = other.assets;
        montages = other.montages;
        moveGraphs = other.moveGraphs;
        entities = other.entities;
        stanceRoom = other.stanceRoom;
        rollbackBlackboard = other.rollbackBlackboard;
        resimulating = other.resimulating;
        position.set(other.position);
        warpTargets.copyFrom(other.warpTargets);
        skeleton = other.skeleton;
        rootMotionScripts = other.rootMotionScripts;
        warpListener = other.warpListener;
        gravity = other.gravity;
        descentGravity = other.descentGravity;
        up.set(other.up);
        gravityAcceleration.set(other.gravityAcceleration);
        overridden = other.overridden;
        pull = other.pull;
        descentPull = other.descentPull;
        groundFriction = other.groundFriction;
        groundLoaded = other.groundLoaded;
        stepHeight = other.stepHeight;
        fluidHeight = other.fluidHeight;
        fluidBelow = other.fluidBelow;
        inLava = other.inLava;
        climbable = other.climbable;
        scaffolding = other.scaffolding;
        mayFly = other.mayFly;
        mayGlide = other.mayGlide;
        underWater = other.underWater;
        usingItem = other.usingItem;
        blind = other.blind;
        fedEnoughToSprint = other.fedEnoughToSprint;
        levitating = other.levitating;
        levitationSpeed = other.levitationSpeed;
        speedFactor = other.speedFactor;
        blockSpeedFactor = other.blockSpeedFactor;
        jumpFactor = other.jumpFactor;
        jumpBoost = other.jumpBoost;
        swimSpeedFactor = other.swimSpeedFactor;
    }
}
