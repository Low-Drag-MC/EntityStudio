package com.lowdragmc.entitystudio.core.movement;

/**
 * What the world looked like at the start of a tick — the <b>only</b> way world state reaches the
 * solver.
 *
 * <p>Sampled once, up front, by the layer that has a {@code Level} to ask. The solver never queries
 * anything: given the same snapshot and the same input it produces the same result, which is what
 * makes a replay a replay rather than a re-simulation against a world that has moved on.
 *
 * <p>Mutable and reused for the same reason {@link MoveInput} is — one of these per entity per tick
 * is a lot of garbage at a thousand entities.
 *
 * <p><b>Facts, not policy.</b> Everything here is something the world says about the body; what to
 * do about it belongs to a mode or a {@link MoveTransition}. "There is a ladder here" is a fact and
 * lives here; "a ladder means climb" is a rule and lives on the table.
 */
public final class MoveEnv {

    /** Vanilla's gravity, blocks/s². 0.08 per tick squared. */
    public static final float VANILLA_GRAVITY = 0.08f * 20f * 20f;

    /** Downward acceleration, blocks/s². Positive. Comes from the entity's own gravity attribute. */
    public float gravity = VANILLA_GRAVITY;

    /**
     * Downward acceleration <b>while already moving downward</b>, blocks/s². Slow falling.
     *
     * <p>A second number rather than a flag on {@link #gravity} because that is exactly the shape
     * vanilla has: {@code LivingEntity.travel} opens with {@code d0 = getGravity()} and then
     * {@code if (falling && hasEffect(SLOW_FALLING)) d0 = min(d0, 0.01)} — the effect is a cap that
     * only applies on the way down, so a levitating jump still rises at full speed and the descent
     * that follows is the slow one. Equal to {@link #gravity} unless something lowers it, so a mode
     * that has never heard of the effect gets it right by asking {@link #gravityFor(float)}.
     */
    public float descentGravity = VANILLA_GRAVITY;

    /**
     * <b>The body's up, this step</b> — Unreal's {@code GetUpDirection}: the state's override, or away
     * from {@link #gravityAcceleration}, or the world's up. Never zero. Resolved by the solver at the
     * top of every step ({@link #resolveGravity}), so a mode reads it rather than working it out.
     */
    public final org.joml.Vector3f up = new org.joml.Vector3f(0f, 1f, 0f);

    /**
     * <b>Gravity, this step</b>, blocks/s², world space — Unreal's {@code GetGravityAcceleration}: the
     * state's override, zero included, or {@link #gravity} pointing down. Resolved with {@link #up}.
     */
    public final org.joml.Vector3f gravityAcceleration =
            new org.joml.Vector3f(0f, -VANILLA_GRAVITY, 0f);

    /** Resolves {@link #up} and {@link #gravityAcceleration} from what the state overrides. */
    public void resolveGravity(GravityOverrides overrides) {
        overrides.gravityAcceleration(gravity, gravityAcceleration);
        overrides.upDirection(up);
        overridden = overrides.hasGravity() || overrides.hasUp();
        // how hard it pulls along -up: Unreal's `VelocityWithGravity · Up` — a gravity that is not
        // along -up keeps only its part along it, which is Unreal's falling mode exactly
        // (FallingMode.cpp:119-141)
        pull = -gravityAcceleration.dot(up);
        // slow falling caps the descent at whatever the world said, and only when it said so
        descentPull = descentGravity < gravity ? Math.min(pull, descentGravity) : pull;
    }

    /**
     * Whether the state overrode gravity or up when this was last resolved. Until something does,
     * {@link #gravityFor} answers from {@link #gravity} and {@link #descentGravity} directly, as it
     * always has — which is also what a mode handed an environment by hand, with no solver to
     * resolve it, gets.
     */
    private boolean overridden;
    /** {@link #gravity} along -{@link #up}, resolved — see {@link #gravityFor}. */
    private float pull = VANILLA_GRAVITY;
    /** {@link #descentGravity}'s counterpart. */
    private float descentPull = VANILLA_GRAVITY;

    /**
     * Horizontal drag of whatever the mover is standing on, as vanilla's 0..1 slipperiness.
     *
     * <p>0.6 is ordinary ground, 0.98 is ice. It is sampled rather than derived because only the
     * world knows which block is under the feet.
     */
    public float groundFriction = 0.6f;

    /** How high the mover may step without jumping. Zero for things that cannot climb a slab. */
    public float stepHeight;

    /** Depth of the fluid the mover is in, in blocks; 0 when dry. */
    public float fluidHeight;

    /** True when the fluid is lava rather than water — they have different drag in vanilla. */
    public boolean inLava;

    /** True when the mover is against something climbable (ladder, vine, scaffolding). */
    public boolean climbable;

    /**
     * True when the climbable the mover is inside is a <b>scaffold</b>.
     *
     * <p>Beside {@link #climbable} rather than folded into it because vanilla gives the two kinds
     * different answers to the same key: {@code handleOnClimbable} holds a crouching body still on a
     * ladder or a vine and lets it descend on scaffolding
     * ({@code d2 < 0 && !getInBlockState().isScaffolding(this) && isSuppressingSlidingDownLadder()}).
     * That difference is the whole reason people build with scaffolding, so it is a fact worth
     * sampling rather than one to approximate.
     */
    public boolean scaffolding;

    /**
     * The world says this body is <b>allowed</b> to fly under its own power — a creative or
     * spectator player's {@code Abilities.mayfly}.
     *
     * <p>⚠️ <b>Permission, not state, and the difference is a decision that was reversed.</b> This
     * field used to be {@code flying}, sampled from {@code Abilities.flying}, which made vanilla's
     * double tap on jump the authority: a mover that had never heard of flight flew anyway, and a
     * dragon whose author wanted no creative flight had no way to say so. The toggle is an action
     * now ({@link MoveFlags#TOGGLE_FLY}) and the answer is state
     * ({@code CharacterMoveBlock.flying}); what stays vanilla's is whether the game mode allows it
     * at all, because that is replicated and saved by vanilla and nothing here should own it.
     *
     * <p>False for anything that is not a player, so a mob or a {@code StudioEntity} never enters
     * {@code es:flying} — a creature that flies does it with a mode of its own.
     */
    public boolean mayFly;

    /**
     * The world says this body is <b>gliding</b> — vanilla's fall-flying flag, i.e. an open elytra.
     *
     * <p>Same division as {@link #flying}: starting a glide, the durability tick and the flag's
     * replication are all vanilla's ({@code LivingEntity.updateFallFlying}, shared flag 7), because
     * cancelling {@code travel} does not stop any of them. What is ours is the physics, which is
     * exactly the part {@code travel} was doing.
     */
    public boolean gliding;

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
     * <p>A value beside a flag rather than a sentinel, because every speed is a legal one — the same
     * reason {@link MoveFlags#LOOK} is a bit rather than an impossible angle. Vanilla's is
     * {@code 0.05 × (amplifier + 1)} per tick, and amplifier 255 wraps to a strong <i>downward</i>
     * pull, which is a real potion and the reason this is not an unsigned magnitude.
     */
    public float levitationSpeed;

    /**
     * Multiplier the body's own <b>movement-speed attribute</b> applies. 1 is unmodified.
     *
     * <p>This is where a potion of Swiftness, a potion of Slowness, soul speed and a mob's speed
     * modifier land. A <i>ratio</i> against the entity's own base value rather than the raw
     * attribute, which is what makes one number work for a player (base 0.1) and a zombie (base
     * 0.23) without the authored walk speed on the prefab meaning something different for each.
     *
     * <p>⚠️ It replaced a field called {@code maxSpeed} that held the raw attribute and that
     * <b>nothing read</b> — sampled every tick, converted to blocks per second, and dropped, exactly
     * as {@link #climbable} was. The visible consequence was that potions did nothing at all to a
     * body an EntityStudio mover was driving.
     */
    public float speedFactor = 1f;

    /** Multiplier the world applies to horizontal speed (soul sand, honey). 1 is neutral. */
    public float blockSpeedFactor = 1f;

    /**
     * Multiplier on how fast this body swims, from effects and attributes. 1 is neutral.
     *
     * <p>Dolphin's grace and the water-movement-efficiency attribute, which in vanilla work by
     * <i>lowering the water's drag</i> rather than by raising a speed — and a lower drag on an
     * exponential approach is a higher terminal speed, which is the part a player notices.
     * {@code SwimmingMode} models the fluid as an approach to a target speed rather than as vanilla's
     * drag chain, so the honest translation is a factor on the target: see
     * {@code MoveEnvSampler.sampleSwimFactor} for the conversion.
     */
    public float swimSpeedFactor = 1f;

    /**
     * Where a montage-driven move finds its montage and clips — see
     * {@link com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove}.
     *
     * <p>Not world state: set by the component that owns this env, carried across
     * {@link #copyFrom} and left alone by {@link #reset()}, so a replayed tick resolves the same
     * asset the recorded one did.
     */
    @org.jetbrains.annotations.Nullable
    public com.lowdragmc.entitystudio.core.montage.MontageAssets assets;

    /**
     * What this body's mesh is actually playing, or null where nothing on the tree plays montages.
     *
     * <p>Unreal's {@code MoverComp->GetPrimaryVisualComponent()->GetAnimInstance()}. Beside
     * {@link #assets} rather than folded into it because they answer different questions: one is the
     * library an asset is resolved from, the other is the runtime playing it.
     *
     * <p>⚠️⚠️⚠️ <b>Nothing that decides where a body goes may read this</b>, and nothing does.
     * {@code MontageRootMotionMove} used to — Unreal's game-thread variant asks it every tick — and
     * that was a real, reported bug: a client advances its montages on the frame and a server on the
     * tick, so the same question has different answers on the two copies and one ran a tick of root
     * motion the other did not. The simulation owns that clock now; see the class comment there, and
     * {@link #resimulating}, which was the failed attempt to paper over the same thing. It stays
     * here because it is genuinely part of the environment a move is offered — a query node may want
     * to know what is playing — and because the constraint is worth stating where it would be
     * violated.
     *
     * <p>Not world state, on the same terms as {@link #assets}.
     */
    @org.jetbrains.annotations.Nullable
    public com.lowdragmc.entitystudio.core.montage.MontagePlayer montages;

    /**
     * Where an authored movement graph is resolved from — see
     * {@link com.lowdragmc.entitystudio.core.movement.graph.MoveGraphAssets}.
     *
     * <p>Beside {@link #assets} and on the same terms: a library rather than world state, carried by
     * {@link #copyFrom} and left alone by {@link #reset()}, so a replayed tick compiles against the
     * same graph the recorded one did. A graph-authored layered move travels as a <b>reference</b>
     * for the reason {@code CompiledMoveGraph.ref} gives, so this is what turns that reference back
     * into something runnable.
     */
    @org.jetbrains.annotations.Nullable
    public com.lowdragmc.entitystudio.core.movement.graph.MoveGraphAssets moveGraphs;

    /**
     * Where another entity is — see {@link EntityLocator}. Beside {@link #assets} and on the same
     * terms: set by the component that owns this env, carried by {@link #copyFrom}, left alone by
     * {@link #reset()}.
     */
    @org.jetbrains.annotations.Nullable
    public EntityLocator entities;

    /**
     * Told of every change of mode, as it happens inside the tick — Unreal's
     * {@code OnMovementModeChanged}, broadcast by its state machine as it advances
     * ({@code MovementModeStateMachine.cpp:891}). Set by the component that owns this env and left
     * alone by {@link #reset()}.
     *
     * <p>⚠️ <b>Not</b> carried by {@link #copyFrom}: a copy is a prediction's, and a mode it only
     * predicted the body into is no change of the body's.
     */
    @org.jetbrains.annotations.Nullable
    public ModeChangeListener modeChanged;

    /** See {@link #modeChanged}. */
    @FunctionalInterface
    public interface ModeChangeListener {
        void changed(String previous, String next);
    }

    /**
     * <b>What tags the body holds</b> — asked by what the simulation does by tag: a root motion move
     * keeping gravity in a mode that says so, falling not landing while landing is disabled. The
     * solver binds its mode table as each step begins; the component hands in the tags added from
     * outside. Carried by {@link #copyFrom}, so a prediction asks the same questions.
     */
    public final StateTags tags = new StateTags();

    /**
     * True while ticks that have already been simulated are being re-run — Unreal's
     * {@code FMoverTimeStep::bIsResimulating}.
     *
     * <p><b>What it gates is anything a move reads from outside the state it rolls back.</b>
     *
     * <p>⚠️⚠️⚠️ <b>Which is not a thing a move may do, and this flag is the evidence.</b> It was
     * added to gate exactly one such read — {@code MontageRootMotionMove} asking the mesh whether
     * its montage was still playing — on the reasoning that a replay must not answer for the
     * present. That is true and it was not enough: gating the read means the replay takes a
     * <i>different branch</i> from the run it is reproducing, so the re-run produced a tick of
     * travel the original never had. Same one-tick divergence, opposite sign. The move now keeps
     * its clock in its own replicated state and the read is gone. Kept as a fact about the frame an
     * authored graph may want to know, and as the warning above: a move that needs this flag to be
     * correct is already reading something it should not.
     *
     * <p>Beside {@link #assets} rather than on {@link MoveInput} deliberately: an input is recorded
     * and replayed verbatim, so a flag living there would describe the original run for ever.
     */
    public boolean resimulating;

    /**
     * <b>How far whatever this body is standing on has moved it this tick</b>, blocks — Unreal's
     * {@code UBasedMovementUtils::ApplyMovementBaseChange}, as the one displacement the solver needs
     * from it.
     *
     * <h2>⭐ A displacement, measured, not a velocity sampled</h2>
     *
     * <p>It is the difference between where {@code MoveState}'s base-relative location puts the body
     * against the platform's <i>last captured</i> transform and against its transform <i>now</i>. So
     * a platform that turns swings its rider around the same arc, which a velocity cannot express at
     * all — that was the previous shape, and it carried a rider in a straight line off the side of a
     * rotating boat.
     *
     * <p>⚠️ Per <b>tick</b>, not per second, and the solver spends it exactly once however many
     * times the tick is sliced. A slice's dt is all the time that is <i>left</i>, so slices sum to
     * more than the tick and anything scaled by one is over-applied on precisely the ticks something
     * interesting happened.
     *
     * <h2>⭐ Swept on its own, before the modes run</h2>
     *
     * <p>As Unreal moves a based body, in a sweep of its own: a rider carried into a wall is scraped
     * off it rather than placed inside it, and what a mode sweeps and reads back as its own movement
     * is only its own.
     *
     * <h2>⚠️ Not the body's velocity while it is carried</h2>
     *
     * <p>A rider's velocity is its own — the speed it walks <i>across</i> the deck — and being carried
     * leaves it alone, as Unreal's based movement does ("keep same velocity",
     * {@code BasedMovementUtils.cpp:519-524}). What the body takes with it when it <b>leaves</b> is
     * {@link #baseVelocity}.
     */
    public final org.joml.Vector3f baseCarry = new org.joml.Vector3f();

    /**
     * <b>How fast what the body stands on is carrying it</b>, blocks per second, world space —
     * Unreal's {@code GetMovementBaseVelocityAtPoint} at the body: {@link #baseCarry} over the tick.
     *
     * <p>What a body leaving the platform keeps. A jump off it adds this — Unreal's three jumps all do
     * ({@code BasicInstantMovementEffects.cpp:224-246}, {@code BasicLayeredMoves.cpp:201-204},
     * {@code MultiJumpLayeredMove.cpp:146-149}) — and so does walking off its edge, "so we carry
     * momentum" ({@code WalkingMode.cpp:393-402}). Zero while nothing carries the body, and while
     * resimulating: a replay does not ask the world where its platforms were.
     */
    public final org.joml.Vector3f baseVelocity = new org.joml.Vector3f();

    /**
     * How far the platform has turned this tick about the body's up, degrees — the twist of its turn, so a deck
     * that only tips turns nobody. Zero when nothing is turning this body.
     *
     * <p>Applied to the body's facing only: Unreal turns the component and keeps the world velocity
     * ({@code BasedMovementUtils.cpp:331-349, 519-524}). Its {@code bIgnoreBaseRotation} is what
     * suppresses this while leaving {@link #baseCarry} alone, which is the honest division — a rider
     * that does not turn with a carousel is still carried around it.
     */
    public float baseCarryYaw;

    /**
     * <b>This mover's blackboard</b> — Unreal's {@code SimBlackboard}, which its modes are handed with
     * every tick. Here because the environment is what every mode, move and rule is already given;
     * see {@link MoverBlackboard} for what may go on it.
     *
     * <p>⚠️ Owned by this environment and never reset by it, since it outlives the tick: neither
     * {@link #reset()} nor {@link #copyFrom} touches it. An environment that is a copy — a
     * prediction's — therefore has a board of its own, and cannot write into the live mover's.
     */
    public final MoverBlackboard blackboard = new MoverBlackboard();

    /**
     * <b>This mover's rollback blackboard</b> — Unreal's {@code URollbackBlackboard}, handed to its
     * modes through the simulation context. See {@link RollbackBlackboard}.
     *
     * <p>⚠️ Unlike {@link #blackboard}, <b>shared</b> by {@link #copyFrom}: a prediction reads the live
     * mover's values and writes into the board's own prediction slots, which the board throws away
     * when the prediction ends — Unreal's prediction wrapper over the same board.
     */
    public RollbackBlackboard rollbackBlackboard = CommonBlackboard.newRollbackBlackboard();

    /**
     * Where the body's feet are at the start of the tick, world blocks.
     *
     * <p>A fact about the world, sampled with the rest: the entity's position is the truth
     * ({@code MoveState} says why it is not state), and a warp that has to know how far the
     * target is reads it from here. On a replay it is the position the replay has reached, which
     * is the right one — see {@code ReplayBackend}.
     */
    public final org.joml.Vector3d position = new org.joml.Vector3d();

    /**
     * The body's warp targets, resolved to world transforms for this tick — what a montage's root
     * motion is warped toward (doc 34). Like {@link #assets}: not world state, set by the component
     * that owns this env from its {@code MotionWarpingComponent}, carried across {@link #copyFrom},
     * left alone by {@link #reset()}. Empty for a body with none.
     */
    public final com.lowdragmc.entitystudio.core.warp.WarpTargetSet warpTargets =
            new com.lowdragmc.entitystudio.core.warp.WarpTargetSet();

    /**
     * The skeleton the body's montages play on, for a warp point that is a bone; null where the
     * body has none, in which case such a window degrades to the root itself. Set with
     * {@link #assets}.
     */
    @org.jetbrains.annotations.Nullable
    public com.lowdragmc.entitystudio.core.skeleton.Skeleton skeleton;

    /**
     * What answers a script root motion window ({@code es:script_root_motion}); null where no
     * script runs — a server with no graph, a test. Set with {@link #assets}.
     */
    @org.jetbrains.annotations.Nullable
    public com.lowdragmc.entitystudio.core.warp.RootMotionProcessor rootMotionScripts;

    /**
     * Who hears a warp window begin, update and end — {@code WarpEvents} in a world, null in a
     * test or wherever no script can run.
     *
     * <p>⚠️⚠️ <b>Here rather than on the move, and that is a fix rather than a preference.</b> The
     * move is created inside {@code solve} ({@code applyMontageRequest}), which runs <i>after</i>
     * the env was sampled — so a listener installed by walking the mover's moves arrives one tick
     * late, and a window that opens on the montage's very first tick raises its begin into nothing.
     * Every lunge whose warp window starts at 0 did exactly that. The move also loses the listener
     * on every rollback, because {@code copy()} does not carry it. Reading it off the env at the
     * moment of use has neither problem.
     */
    @org.jetbrains.annotations.Nullable
    public com.lowdragmc.entitystudio.core.warp.MotionWarping.Listener warpListener;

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
        stepHeight = 0f;
        fluidHeight = 0f;
        inLava = false;
        climbable = false;
        scaffolding = false;
        mayFly = false;
        gliding = false;
        underWater = false;
        usingItem = false;
        blind = false;
        fedEnoughToSprint = true;
        levitating = false;
        levitationSpeed = 0f;
        speedFactor = 1f;
        blockSpeedFactor = 1f;
        swimSpeedFactor = 1f;
    }

    public boolean inFluid() {
        return fluidHeight > 0f;
    }

    /**
     * The gravity that applies to a body currently moving at {@code velocityY}.
     *
     * <p>Every mode that pulls a body down asks this rather than reading {@link #gravity}, so slow
     * falling reaches a mode written before the effect existed. Vanilla's own test is
     * {@code getDeltaMovement().y <= 0}, evaluated once at the top of {@code travel}.
     *
     * <p>⭐ Along the body's up (doc 43): {@code velocityY} is the body's vertical — a mode runs in
     * the body's frame — and the answer is how hard its gravity pulls along -up, overridden or not.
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
        stepHeight = other.stepHeight;
        fluidHeight = other.fluidHeight;
        inLava = other.inLava;
        climbable = other.climbable;
        scaffolding = other.scaffolding;
        mayFly = other.mayFly;
        gliding = other.gliding;
        underWater = other.underWater;
        usingItem = other.usingItem;
        blind = other.blind;
        fedEnoughToSprint = other.fedEnoughToSprint;
        levitating = other.levitating;
        levitationSpeed = other.levitationSpeed;
        speedFactor = other.speedFactor;
        blockSpeedFactor = other.blockSpeedFactor;
        swimSpeedFactor = other.swimSpeedFactor;
    }
}
