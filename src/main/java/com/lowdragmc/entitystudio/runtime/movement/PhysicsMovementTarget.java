package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementBase;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.minebox3d.mc.CollisionCategories;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.CastResult;
import com.lowdragmc.minebox3d.physics.Filter;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.MassData;
import com.lowdragmc.minebox3d.physics.MoverJoint;
import com.lowdragmc.minebox3d.physics.MoverJointDef;
import com.lowdragmc.minebox3d.physics.PogoJoint;
import com.lowdragmc.minebox3d.physics.PogoJointDef;
import com.lowdragmc.minebox3d.physics.QueryFilter;
import com.lowdragmc.minebox3d.physics.Shape;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The physics backend's executor (doc 61 §3.2), as Unreal's ChaosMover: the entity is a body in its level's physics,
 * and the physics moves it. The modes are unchanged. What they ask of {@link #sweep} moves nothing but is answered by a
 * query, and the frame's end ({@link #drive}, ChaosMover's post-sim) gives the body the velocity the modes ended the
 * frame on, as ChaosMover does:
 * <ul>
 *   <li>in a mode on the ground, a Box3D mover joint drives it across what it stands on, by a force limited to what
 *       reaches that velocity within the tick (UE's motion target scaling), and a pogo joint holds it {@link #hover}
 *       above that and weighs it down;</li>
 *   <li>in any other mode, its velocity is the one asked (UE's air executor);</li>
 *   <li>off the ground into the air, the reaction is an impulse into a body it leaves (ChaosCharacterJumpCheck).</li>
 * </ul>
 * So it pushes crates, tips planks and kicks off what it jumps from, one body among the others.
 *
 * <p>Each tick the mover first reads the body as the last steps left it ({@link #pull}) and puts the entity there, then
 * the modes run, then the level steps. Velocities are relative to the point it stands on, and it turns with what it
 * stands on, as UE's ground constraint has it. The mover keeps no movement base of its own: the joints carry the body.
 *
 * <p>A character's, upright: the physics target a mover gets unless it gives its own
 * ({@link MovementComponent#createPhysicsTarget}).
 */
public final class PhysicsMovementTarget extends PhysicsBodyTarget implements LevelPhysics.TickListener {

    /** m/s² of drive across the ground at least: UE's walking executor's 2000 N on its 100 kg character. */
    private static final float GROUND_ACCELERATION = 20;
    /**
     * The pogo, as Box3D's dynamic mover sample has it: Hz, damping, and its pull and push as multiples of the body's
     * weight. Its spring corrects the height by velocity and that velocity is relaxed away each substep, so a limit
     * near the weight lets it climb a centimetre a tick: the sample's 100 is no limit to speak of.
     */
    private static final float POGO_HERTZ = 3, POGO_DAMPING = 0.8f, POGO_FORCE = 100;
    /** m/s up, relative to the ground, past which a shove takes it off the ground. */
    private static final float LIFT_OFF_SPEED = 1;

    private static final float TICK_SECONDS = 1 / 20f;
    private static final float GRAVITY = -LevelPhysics.GRAVITY;
    /** What the body meets, and so what it stands on: everything but entities, which meet it through vanilla's push. */
    private static final QueryFilter MEETS = new QueryFilter(CollisionCategories.ENTITY, ~CollisionCategories.ENTITY);
    /**
     * The ground is looked for with a ball inside the capsule's foot, as UE's ground query is a sweep of its radius: half
     * the foot's, so what the capsule is pressed against beside it is not stood on.
     */
    private static final float QUERY_RADIUS_SCALE = 0.5f;
    /** The steepest ground stood on: the hit's normal at least this far up (45°). */
    private static final float MIN_GROUND_NORMAL_Y = 0.7f;
    /** The least it hovers, blocks; a box lower than twice this, or narrower, stays with the default backend. */
    private static final float MIN_HOVER = 0.05f;
    /** How far off the ground its feet may be held and still be put on it: the spring's give, not a step. */
    private static final double FEET_ON_THE_GROUND = 0.05;

    private static final Quaternionfc UPRIGHT = new Quaternionf();
    public static final String BODY_NAME = "es:physics_mover";

    private final Entity entity;
    private final EntityMovementTarget looks;
    private final LevelPhysics physics;
    private final Body body;
    /** A static body for the joints to hold to where the ground is the world's. */
    private final Body anchor;
    /** The entity's mass, kg, as the body was made: a crouch does not make it lighter. */
    private final float mass;
    /** The capsule, made again when the entity's box or step height changes ({@link #reshapeIfChanged}). */
    private Shape capsule;
    /** Whether the capsule meets anything: the entity's physics collision as last followed. */
    private boolean collides;

    private float shapedWidth, shapedHeight, shapedStep;
    private float hover;
    private Geometry.Sphere foot;
    private MoverJoint drive;
    private Body driveBase;

    @Nullable
    private PogoJoint pogo;

    private final CastResult ground = new CastResult();
    private final CastResult probe = new CastResult();
    private boolean grounded;
    /** Jumped or shoved up: off the ground, whatever is in reach, until it stops rising from what is under it. */
    private boolean airborne;
    /** How fast the point it stands on moves, m/s; zero in the air. */
    private final Vector3f groundVelocity = new Vector3f();
    /** How fast what it stands on moves at its centre: what the drive is measured against. */
    private final Vector3f groundCentreVelocity = new Vector3f();
    /** What it stood on at the last read, and how that was turned then: its turn since is the body's. */
    @Nullable
    private Body turnedWith;

    private final Quaternionf turnedFrom = new Quaternionf();
    /** What the pogo and the drive hold to: the ground's body, or the {@link #anchor}. */
    private Body standingOn;
    /** The body's velocity relative to the ground at the frame's start, m/s. */
    private final Vector3f pulledVelocity = new Vector3f();
    /** Where this frame's moves asked so far would have put it, from where it started: each query goes on from there. */
    private final Vector3d cursor = new Vector3d();
    /** How far down this frame's moves came onto a floor with no ground in the pogo's reach, blocks. */
    private float stepDown;
    /** Whether this frame's moves came down onto a floor. */
    private boolean landed;
    /** What a web or a berry bush slows this frame's move to, per world axis; taken at the frame's start. */
    private final Vector3f slowdown = new Vector3f(1f);
    /** The frame's slowdown put back by a {@link #rewind}: the frame run again takes it, not the entity's now. */
    private boolean slowdownHeld;

    private final Vector3f driven = new Vector3f();
    /**
     * The body's move to touch at the frame's end: from where, and at what velocity it set out (m/s), which is the
     * velocity at the start of the frame the move came of, before that frame's landing stopped it.
     */
    private final Vector3d touchFrom = new Vector3d();

    private final Vector3f cameWith = new Vector3f();
    private boolean touchPending;
    /** The body's velocity at the last pull, m/s. */
    private final Vector3f lastPulled = new Vector3f();
    /** Where the entity was last put, to tell a move by something else from ours. */
    private final Vector3d placed = new Vector3d();
    /** Where the move to touch sets out from: the last pull or put, not {@link #followBody}, which is where it ends. */
    private final Vector3d movedFrom = new Vector3d();
    /** The entity's tick count at the last steps: unchanged, it did not tick, and its body stands still. */
    private int tickSeen;

    private boolean destroyed;
    /**
     * What the last {@link #pull} left: a frame's start, as the mover's snapshot of it is taken after the pull, and so
     * what running that frame again starts from.
     */
    private final Memo pulledTo = new Memo();

    /**
     * What a frame starts from that the bodies do not hold (on the ground or thrown off it, what it stood on and how
     * that was turned), for a client running its frames again (doc 61 §3.9). The bodies' own state is the rewind's.
     */
    public static final class Memo implements PhysicsBodyTarget.Memo {
        private boolean grounded, airborne;

        @Nullable
        private Body turnedWith;

        private final Quaternionf turnedFrom = new Quaternionf();
        /** The move the frame touches at its end and the web's slowdown it took: the frame run again does the same. */
        private boolean touchPending;

        private final Vector3d touchFrom = new Vector3d();
        private final Vector3f cameWith = new Vector3f();
        private final Vector3f lastPulled = new Vector3f();
        private final Vector3f slowdown = new Vector3f(1f);

        public void copyFrom(Memo other) {
            grounded = other.grounded;
            airborne = other.airborne;
            turnedWith = other.turnedWith;
            turnedFrom.set(other.turnedFrom);
            touchPending = other.touchPending;
            touchFrom.set(other.touchFrom);
            cameWith.set(other.cameWith);
            lastPulled.set(other.lastPulled);
            slowdown.set(other.slowdown);
        }
    }

    private PhysicsMovementTarget(Entity entity, LevelPhysics physics) {
        this.entity = entity;
        this.looks = new EntityMovementTarget(entity);
        this.physics = physics;
        shapedWidth = entity.getBbWidth();
        shapedHeight = entity.getBbHeight();
        shapedStep = entity.maxUpStep();
        hover = hoverOf(shapedHeight, shapedStep);
        BodyDef def = new BodyDef()
                .type(BodyType.DYNAMIC)
                .position(entity.getX(), entity.getY() + hover, entity.getZ())
                .enableSleep(false)
                .fixedRotation(true)
                .name(BODY_NAME);
        body = physics.createBody(def);
        // what the entity's proxy was: bodies that never meet the entity (its own ragdoll's) never meet this either
        body.setTag(EntityShapes.tagOf(entity));
        collides = EntityShapes.hasPhysicsCollision(entity);
        capsule = makeCapsule(shapedWidth, shapedHeight);
        float massOf = physics.entities().massOf(entity);
        MassData data = body.massData(new MassData());
        mass = Float.isFinite(massOf) && massOf > 0 ? massOf : data.mass;
        weigh();
        LevelBodies.setIgnoredEntity(body, entity);
        LevelBodies.setSynced(body, true);
        // it meets no entity's proxy (its mask): none is made round it
        LevelBodies.setPushedByEntities(body, Boolean.FALSE);
        anchor = physics.createBody(new BodyDef()
                .position(entity.getX(), entity.getY(), entity.getZ())
                .name(BODY_NAME + "_anchor"));
        drive = makeDrive(anchor);
        standingOn = anchor;
        placed.set(entity.getX(), entity.getY(), entity.getZ());
        movedFrom.set(placed);
        tickSeen = entity.tickCount - 1;
        physics.addTickListener(this);
    }

    /** A body for {@code entity} in its level's physics, or {@code null} where there is none, or its box is too small. */
    @Nullable
    public static PhysicsMovementTarget create(Entity entity) {
        if (!fits(entity.getBbWidth(), entity.getBbHeight())) {
            return null;
        }
        LevelPhysics physics;
        try {
            physics = LevelPhysics.of(entity.level());
        } catch (WrongThreadException wrong) {
            return null;
        }
        return physics == null ? null : new PhysicsMovementTarget(entity, physics);
    }

    private static boolean fits(float width, float height) {
        return width >= MIN_HOVER && height >= 2 * MIN_HOVER;
    }

    private static float hoverOf(float height, float step) {
        return Math.clamp(step, MIN_HOVER, height / 2);
    }

    /** The capsule over the hover, as wide as the box; a ball where the box is too squat for a capsule. */
    private Shape makeCapsule(float width, float height) {
        float top = height - hover;
        float radius = Math.min(width / 2, top / 2);
        foot = new Geometry.Sphere(0, 0, 0, radius * QUERY_RADIUS_SCALE);
        ShapeDef shape = new ShapeDef().density(1);
        // the joints do the moving: friction would fight them
        shape.baseMaterial.friction = 0;
        shape.filter.categoryBits = CollisionCategories.ENTITY;
        shape.filter.maskBits = maskOf(collides);
        // the tags are asked of a pair only where one of its shapes asks the custom filter (Body.setIgnoredTag)
        shape.enableCustomFiltering = true;
        Geometry geometry = top - 2 * radius > 1.0E-3f
                ? new Geometry.Capsule(0, radius, 0, 0, top - radius, 0, radius)
                : new Geometry.Sphere(0, radius, 0, radius);
        return body.createShape(shape, geometry);
    }

    private static long maskOf(boolean collides) {
        return collides ? ~CollisionCategories.ENTITY : 0;
    }

    /**
     * The capsule colliding as the entity's physics collision says ({@code EntityShapes}, a body shape's switch). Off, as
     * a game turns its character's capsule off when the ragdoll takes over, it meets nothing: a crate rolled at it goes
     * through, and it stands on what the ground query finds as ever (ChaosMover's capsule with no collision). The
     * default backend falls through a body it stood on then; this one still stands on it, because a capsule let into
     * the body would be inside it when it collides again, and the two would be thrown apart. Either way the blocks are
     * its moves' to meet (doc 61 §3.11 A).
     */
    private void followPhysicsCollision() {
        boolean on = EntityShapes.hasPhysicsCollision(entity);
        if (on != collides) {
            collides = on;
            Filter filter = capsule.filter(new Filter());
            capsule.setFilter(filter.categoryBits, maskOf(on), filter.groupIndex, true);
        }
    }

    private void weigh() {
        MassData data = body.massData(new MassData());
        if (data.mass > 0) {
            data.inertia.scale(mass / data.mass);
            data.mass = mass;
            body.setMassData(data);
        }
    }

    /**
     * The capsule made again for the box the entity has now (a crouch, a swim, a body shape changed) and the step height
     * it has now, its feet where they were.
     */
    private void reshapeIfChanged() {
        float width = entity.getBbWidth(), height = entity.getBbHeight(), step = entity.maxUpStep();
        if (width == shapedWidth && height == shapedHeight && step == shapedStep || !fits(width, height)) {
            return;
        }
        shapedWidth = width;
        shapedHeight = height;
        shapedStep = step;
        float was = hover;
        hover = hoverOf(height, step);
        capsule.destroy(false);
        capsule = makeCapsule(width, height);
        weigh();
        if (hover != was) {
            Vector3d at = body.position(new Vector3d());
            Vector3f keep = body.linearVelocity(new Vector3f());
            body.setTransform(at.x, at.y + hover - was, at.z, UPRIGHT, true);
            body.setLinearVelocity(keep.x, keep.y, keep.z);
            // its rest is the hover
            releasePogo();
        }
    }

    @Override
    public Body body() {
        return body;
    }

    @Override
    public Entity entity() {
        return entity;
    }

    @Override
    public boolean isFor(Entity entity) {
        return !destroyed
                && entity == this.entity
                && body.isValid()
                && anchor.isValid()
                && LevelPhysics.existing(entity.level()) == physics;
    }

    /**
     * The entity's feet on the blocks they were held over, before something else moves it: the spring holds the body to a
     * hair, and {@code Entity.move} takes a box a hair inside the floor for one already through it and lets it fall.
     */
    public void standOnTheGround() {
        AABB box = entity.getBoundingBox();
        double top = box.minY;
        for (VoxelShape shape : entity.level().getBlockCollisions(entity, box.setMaxY(box.minY + hover))) {
            top = Math.max(top, shape.max(Direction.Axis.Y));
        }
        if (top > box.minY && top - box.minY <= hover) {
            entity.setPos(entity.getX(), entity.getY() + (top - box.minY), entity.getZ());
        }
    }

    @Override
    protected void letGo() {
        standOnTheGround();
    }

    /** See {@link #pulledTo}. */
    @Override
    protected PhysicsBodyTarget.Memo remember(@Nullable PhysicsBodyTarget.Memo into) {
        Memo memo = into instanceof Memo own ? own : new Memo();
        memo.copyFrom(pulledTo);
        return memo;
    }

    /**
     * Back at a frame's start to run it again, as {@code memo} has it: the bodies put back by the rewind, the entity by
     * the mover, and recorded as put there, so the next {@link #pull} reads the body rather than take the entity's place
     * for a move by something else. That pull reads again what the frame's own read: on a ground turned meanwhile, only
     * the turn since.
     */
    @Override
    protected void rewind(PhysicsBodyTarget.Memo remembered) {
        Memo memo = (Memo) remembered;
        grounded = memo.grounded;
        airborne = memo.airborne;
        turnedWith = memo.turnedWith;
        turnedFrom.set(memo.turnedFrom);
        placed.set(entity.getX(), entity.getY(), entity.getZ());
        movedFrom.set(placed);
        touchPending = memo.touchPending;
        touchFrom.set(memo.touchFrom);
        cameWith.set(memo.cameWith);
        lastPulled.set(memo.lastPulled);
        // the web's slowdown the frame took; what the frames being run again left on the entity goes with them
        slowdown.set(memo.slowdown);
        slowdownHeld = true;
        looks.takeWhatSlowsTheMove(new Vector3f());
    }

    /** The entity put where it is, not moved by something else: the body stays the truth of where it is. */
    @Override
    protected void keepTheBody() {
        placed.set(entity.getX(), entity.getY(), entity.getZ());
        movedFrom.set(placed);
    }

    @Override
    public LevelPhysics physics() {
        return physics;
    }

    /** Its bodies gone, and the joints with them. */
    @Override
    public void destroy() {
        if (destroyed) {
            return;
        }
        destroyed = true;
        physics.removeTickListener(this);
        if (body.isValid()) {
            body.destroy();
        }
        if (anchor.isValid()) {
            anchor.destroy();
        }
    }

    private boolean isValid() {
        return !destroyed && body.isValid() && anchor.isValid();
    }

    /**
     * Before the level's steps: an entity that did not tick (its chunk keeps it but does not tick it) stands still, and so
     * does its body, rather than walk on at its last ask. One that ticked without running its mover otherwise goes on at
     * it, as UE's ChaosMover goes on at the last input.
     */
    @Override
    public void beforeSteps(LevelPhysics physics) {
        if (entity.tickCount == tickSeen) {
            stop();
        }
        tickSeen = entity.tickCount;
    }

    /**
     * One its mover holds ({@link #holdStill}) stands still before the tick's first step: a tick run again too, which
     * {@link #beforeSteps} is not told of.
     */
    @Override
    public void beforeStep(LevelPhysics physics, int step, float timeStep) {
        if (step == 0 && heldStill) {
            heldStill = false;
            stop();
        }
    }

    private void stop() {
        if (isValid()) {
            drive.setLinearVelocity(0, 0, 0);
            body.setLinearVelocity(0, 0, 0);
            // not sinking either, until the next pull
            body.setGravityScale(0);
        }
    }

    /** This tick's steps leave it where it is, as for an entity that did not tick: the world round it has not arrived. */
    @Override
    protected void holdStill() {
        heldStill = true;
    }

    private boolean heldStill;

    /**
     * Start of the mover's tick: the entity put where the body is, with the velocity it has relative to what it stands
     * on (m/s) and the turn that has made since, as UE's ChaosMover starts a step from the last one's physics. An entity
     * moved by something else since it was last put (a {@code /tp}, a piston) takes the body with it instead.
     *
     * <p>The body's move since is the entity's. At the frame's end ({@link #drive}) it gets what every entity move gets
     * besides colliding (the fall, the footsteps, the blocks it lands on and walks into) through the default backend's
     * steps for a move made without {@code Entity.move} ({@link EntityMovementTarget#afterAMoveTheyMade}): the physics
     * met the blocks.
     *
     * @param turnsWithGround whether the facing turns with what it stands on: the mover's Ignore Base Rotation, off
     */
    @Override
    protected void pull(MoveState state, boolean turnsWithGround) {
        if (!isValid()) {
            return;
        }
        reshapeIfChanged();
        followPhysicsCollision();
        boolean putElsewhere = placed.distanceSquared(entity.getX(), entity.getY(), entity.getZ()) > 1.0E-8;
        if (putElsewhere) {
            Vector3f keep = body.linearVelocity(new Vector3f());
            body.setTransform(entity.getX(), entity.getY() + hover, entity.getZ(), UPRIGHT, true);
            body.setLinearVelocity(keep.x, keep.y, keep.z);
        }
        double x0 = movedFrom.x, y0 = movedFrom.y, z0 = movedFrom.z;
        Vector3d at = body.position(new Vector3d());
        anchor.setTransform(at.x, at.y - hover, at.z, UPRIGHT, false);
        Vector3f velocity = body.linearVelocity(new Vector3f());
        // the frame's end takes it off again; with no frame run this tick it falls as any body
        body.setGravityScale(1);
        standingOn = findGround(at, velocity);
        double feet = feetAt(at, false);
        entity.setPos(at.x, feet, at.z);
        placed.set(entity.getX(), entity.getY(), entity.getZ());
        movedFrom.set(placed);
        turnWith(standingOn, state, turnsWithGround);
        // until the frame's end says otherwise: stand on what it stands on
        drive.setMaxForce(grounded ? mass * GROUND_ACCELERATION : 0);
        drive.setLinearVelocity(
                groundVelocity.x - groundCentreVelocity.x, 0, groundVelocity.z - groundCentreVelocity.z);
        entity.setDeltaMovement(velocity.x * TICK_SECONDS, velocity.y * TICK_SECONDS, velocity.z * TICK_SECONDS);
        entity.setOnGround(grounded);
        // the move since, touched at the frame's end (drive), and again when the frame is run again, as the default
        // backend's Entity.move is; a frame not run leaves it to the next
        if (putElsewhere) {
            touchPending = false;
        } else if (!touchPending) {
            touchPending = true;
            touchFrom.set(x0, y0, z0);
            cameWith.set(lastPulled);
        }
        lastPulled.set(velocity);
        // what a web left for this frame's move, at its start: a frame run again takes what it took the first time
        if (slowdownHeld) {
            slowdownHeld = false;
        } else {
            looks.takeWhatSlowsTheMove(slowdown);
        }
        state.velocity.set(velocity).sub(groundVelocity);
        pulledVelocity.set(state.velocity);
        cursor.zero();
        stepDown = 0;
        landed = false;
        pulledTo.grounded = grounded;
        pulledTo.airborne = airborne;
        pulledTo.turnedWith = turnedWith;
        pulledTo.turnedFrom.set(turnedFrom);
        pulledTo.touchPending = touchPending;
        pulledTo.touchFrom.set(touchFrom);
        pulledTo.cameWith.set(cameWith);
        pulledTo.lastPulled.set(lastPulled);
        pulledTo.slowdown.set(slowdown);
    }

    /**
     * Where the steps left the body, as {@link #pull} reads it: standing as the frame's start found it, its feet on what
     * is under them now (a lift has moved on). An entity moved by something else since it was last put (a piston, a
     * teleport by something ticking after it) stays there, for the next pull to take the body with it.
     */
    @Override
    protected void followBody(MoveState state) {
        if (!isValid() || placed.distanceSquared(entity.getX(), entity.getY(), entity.getZ()) > 1.0E-8) {
            return;
        }
        Vector3d at = body.position(new Vector3d());
        entity.setPos(at.x, feetAt(at, true), at.z);
        placed.set(entity.getX(), entity.getY(), entity.getZ());
        state.velocity.set(body.linearVelocity(new Vector3f())).sub(groundVelocity);
    }

    /**
     * The feet of a body at {@code at}. Standing, on what they stand on: the spring holds the body a few millimetres off
     * its rest, and vanilla takes feet a hair under a block's top for feet in that block. Its shadow, drawn on the blocks
     * under the feet's block, goes, and a mob's move control jumps at it.
     *
     * @param castAgain no block top in reach: the foot cast from {@code at}, not the frame start's {@link #ground}
     */
    private double feetAt(Vector3d at, boolean castAgain) {
        double feet = at.y - hover;
        if (!grounded) {
            return feet;
        }
        double floor = blockTopUnder(at.x, feet, at.z);
        if (!Double.isNaN(floor)) {
            return floor;
        }
        CastResult under = ground;
        if (castAgain) {
            if (!castFoot(at, hover * 2 + 0.05f, probe)) {
                return feet;
            }
            under = probe;
        }
        // a rigid body, which no block collision sees: where the foot met it
        double met = under.point(new Vector3d()).y;
        return Math.abs(feet - met) < FEET_ON_THE_GROUND ? met : feet;
    }

    /**
     * The top of the blocks under feet at {@code (x, feet, z)} within {@link #FEET_ON_THE_GROUND} either way, exactly,
     * by the collision {@code Entity.move} puts a body's feet on them with, so the two backends stand at the same height;
     * NaN where none is that close.
     */
    private double blockTopUnder(double x, double feet, double z) {
        AABB from = entity.getBoundingBox()
                .move(x - entity.getX(), feet + FEET_ON_THE_GROUND - entity.getY(), z - entity.getZ());
        double reach = -2 * FEET_ON_THE_GROUND;
        double made = Entity.collideBoundingBox(entity, new Vec3(0, reach, 0), from, entity.level(), List.of()).y;
        return made > reach ? from.minY + made : Double.NaN;
    }

    /**
     * The ground in reach under the foot (the body it is, or the world's where that is still) and what it stands on (the
     * anchor in the air); a pogo it stands on is moved onto it, while the frame's end makes or lets go of one. Reaches
     * further down while it stands, so the spring finds the ground again over a step down; thrown off the ground, it
     * lands once it stops rising from what is under it (a rising lift included).
     */
    private Body findGround(Vector3d at, Vector3f velocity) {
        float reach = hover * (grounded ? 2 : 1) + 0.05f;
        boolean hit = castFoot(at, reach, ground);
        Body under = hit ? ground.body() : null;
        Body holder = under != null && under.isValid() && under.type() != BodyType.STATIC ? under : anchor;
        if (holder == anchor) {
            groundVelocity.zero();
            groundCentreVelocity.zero();
        } else {
            holder.pointVelocity(at.x, at.y - hover, at.z, groundVelocity);
            holder.linearVelocity(groundCentreVelocity);
        }
        if (airborne && velocity.y - groundVelocity.y <= 0) {
            airborne = false;
        }
        grounded = hit && !airborne;
        if (grounded) {
            if (pogo != null && pogo.isValid()) {
                hold(holder);
            }
        } else {
            releasePogo();
            groundVelocity.zero();
            groundCentreVelocity.zero();
            holder = anchor;
        }
        if (holder != driveBase) {
            if (drive.isValid()) {
                drive.destroy(false);
            }
            drive = makeDrive(holder);
        }
        return holder;
    }

    /** What it stands on turned since the last read: so much is the body's facing turned (UE's ground constraint). */
    private void turnWith(Body holder, MoveState state, boolean turnsWithGround) {
        if (holder == anchor) {
            turnedWith = null;
            return;
        }
        Quaternionf now = holder.rotation(new Quaternionf());
        if (turnsWithGround && turnedWith == holder) {
            Quaternionf turn = now.mul(turnedFrom.conjugate(new Quaternionf()), new Quaternionf());
            state.yaw = MovementUtils.wrapDegrees(
                    state.yaw + MovementUtils.twistYawDegrees(turn.x, turn.y, turn.z, turn.w, MovementUtils.WORLD_UP));
        }
        turnedWith = holder;
        turnedFrom.set(now);
    }

    /**
     * The pogo on the ground found, on {@code holder}: kept while it is the same body and moved to where the ground is
     * now; made again on another, warm started from the last, as Box3D's sample does.
     */
    private void hold(Body holder) {
        Vector3d point = ground.point(new Vector3d());
        Vector3d origin = holder.position(new Vector3d());
        Vector3f local = holder.rotation(new Quaternionf())
                .conjugate()
                .transform(new Vector3f(
                        (float) (point.x - origin.x), (float) (point.y - origin.y), (float) (point.z - origin.z)));
        if (pogo != null && pogo.isValid() && pogo.bodyA() == holder) {
            pogo.setLocalFrameA(local.x, local.y, local.z, UPRIGHT);
            return;
        }
        float impulse = 0, speed = 0;
        if (pogo != null && pogo.isValid()) {
            impulse = pogo.impulse();
            speed = pogo.currentSpeed();
        }
        releasePogo();
        float weight = mass * GRAVITY;
        // colliding still: a joint's two bodies otherwise pass through each other, and it would sink into a crate it
        // stands on
        PogoJointDef def = new PogoJointDef()
                .bodies(holder, body)
                .normal(0, 1, 0)
                .spring(POGO_HERTZ, POGO_DAMPING, hover)
                .maxForces(POGO_FORCE * weight, POGO_FORCE * weight)
                .collideConnected(true);
        def.localFrameA(local.x, local.y, local.z, UPRIGHT);
        def.impulse = impulse;
        def.velocity = speed;
        pogo = physics.world().createJoint(def);
    }

    /**
     * Whether there is ground within {@code reach} below the capsule's foot, into {@code out}: a ball inside the foot swept
     * down, as UE's ground query sweeps one. A ray down the middle would miss a ledge the foot still stands on, and the
     * terrain along a block's face.
     */
    private boolean castFoot(Vector3d at, float reach, CastResult out) {
        float lift = foot.radius() + 0.05f;
        // not its own ragdoll and cloth, which never meet it: let into the level by a blow, they hang about its feet
        return physics.world()
                        .castShapeClosest(
                                foot,
                                at.x,
                                at.y + lift,
                                at.z,
                                UPRIGHT,
                                0,
                                -(reach + 0.05f),
                                0,
                                MEETS,
                                EntityShapes.tagOf(entity),
                                out)
                && out.body() != body
                && out.normal(new Vector3f()).y >= MIN_GROUND_NORMAL_Y;
    }

    private MoverJoint makeDrive(Body base) {
        driveBase = base;
        return physics.world()
                .createJoint(new MoverJointDef().bodies(base, body).maxForce(0).collideConnected(true));
    }

    private void releasePogo() {
        if (pogo != null && pogo.isValid()) {
            pogo.destroy(false);
        }
        pogo = null;
    }

    /**
     * The move a mode asks, answered and not made; the frame's end drives the body ({@link #drive}). How far the
     * entity's box gets along {@code delta} among the blocks, by the collision {@code Entity.move} sweeps with, and so
     * what stopped it across its way or along its up. Along its up the whole box, feet and all, as {@code Entity.move}
     * takes it first: it comes down onto a floor where its feet meet it. Across, only the box the capsule fills, over
     * the {@link #hover}: what is lower, the pogo steps it up onto. Each move goes on from where the ones before it this
     * frame got to. MineBox3D's bodies are not met here (MineBox3D adds them only inside an {@code Entity.move}) but in
     * the physics, where the body pushes what moves. Unreal tells its modes of no wall at all; ours climb out of water,
     * up ladders and stop sprinting by it (doc 61 §3.11 A).
     *
     * <p>On the ground for a move not going up, where the ground is in the foot's reach or the move came down on something.
     */
    @Override
    public void sweep(Vector3f delta, SweepResult out) {
        out.reset();
        if (!isValid()) {
            out.moved.set(delta);
            out.onGround = grounded;
            return;
        }
        Level level = entity.level();
        // the move the body will make: slowed by a web; a sneaking player cut back from an edge, which stops it as a
        // wall would, since it is the velocity that moves the body and the mode keeps what it is told got through
        Vec3 slowed = new Vec3(delta.x * slowdown.x, delta.y * slowdown.y, delta.z * slowdown.z);
        Vec3 wanted = looks.backedOffFromAnEdge(slowed);
        AABB box = entity.getBoundingBox().move(cursor.x, cursor.y, cursor.z);
        double madeY = wanted.y == 0
                ? 0
                : Entity.collideBoundingBox(
                                entity,
                                new Vec3(0, wanted.y, 0),
                                box,
                                level,
                                level.getEntityCollisions(entity, box.expandTowards(0, wanted.y, 0)))
                        .y;
        out.verticalCollision = !Mth.equal(wanted.y, madeY);
        madeY = cut(wanted.y, madeY);
        AABB across = box.move(0, madeY, 0);
        across = across.setMinY(Math.min(across.maxY, across.minY + hover));
        Vec3 asked = new Vec3(wanted.x, 0, wanted.z);
        Vec3 made = Entity.collideBoundingBox(
                entity, asked, across, level, level.getEntityCollisions(entity, across.expandTowards(asked)));
        out.horizontalCollision = !Mth.equal(slowed.x, made.x) || !Mth.equal(slowed.z, made.z);
        double mx = cut(asked.x, made.x), mz = cut(asked.z, made.z);
        cursor.add(mx, madeY, mz);
        // in the mode's terms, before the web: the frame's end slows the body once (drive), and a mode taking up what
        // got through a wall would have it slowed twice
        out.moved.set((float) (mx / slowdown.x), (float) (madeY / slowdown.y), (float) (mz / slowdown.z));
        // thrown off the ground, the floor it was thrown off is not landed on until it stops rising: the body is still
        // where it was thrown from when the frame asks
        boolean cameDown = out.verticalCollision && delta.y < 0 && !airborne;
        out.onGround = delta.y <= 0 && (grounded || cameDown);
        if (cameDown) {
            cameDown();
        }
    }

    /**
     * This frame's moves came down onto a floor where they are now: the body goes there within the tick when nothing
     * holds it up ({@link #drive}), and the fall ends there.
     */
    private void cameDown() {
        landed = true;
        if (!grounded) {
            stepDown = Math.max(stepDown, (float) -cursor.y);
        }
    }

    /**
     * What a move cut along one axis gets: none where what is left is within the gap Box3D keeps a body off what it rests
     * against ({@code B3_MESH_REST_OFFSET}, a linear slop). The body never closes it, and a sprint into a wall would
     * otherwise read as brushing along it every tick.
     */
    private static double cut(double asked, double made) {
        return !Mth.equal(asked, made) && Math.abs(made) < REST_GAP ? 0 : made;
    }

    /** Twice the gap Box3D keeps: what is cut that close is cut where it is. */
    private static final double REST_GAP = 2 * Geometry.LINEAR_SLOP;

    /**
     * The frame's end, ChaosMover's post-sim: the body given the velocity the frame ended on ({@code SetV}), after
     * everything the modes did to it, a move's own and what they set after it (a climb out of the water, a pull up a
     * ladder). On the ground or in the air as the mode it ended in is: Unreal has each mode's executor say so (its
     * walking executor's ground constraint, its air executor's none), ours the mode's own tag.
     *
     * @param groundMode whether the mode the frame ended in is one on the ground ({@code mover.is_on_ground})
     */
    @Override
    protected void drive(MoveState state, boolean groundMode) {
        if (!isValid()) {
            return;
        }
        if (touchPending) {
            // after the modes, as Entity.move's aftermath comes inside the default backend's sweep: what the blocks
            // give back (a slime block's bounce) goes into the next frame, not into this frame's fall being stopped
            touchPending = false;
            Vec3 now = entity.getDeltaMovement();
            entity.setDeltaMovement(cameWith.x * TICK_SECONDS, cameWith.y * TICK_SECONDS, cameWith.z * TICK_SECONDS);
            looks.afterAMoveTheyMade(
                    touchFrom.x, touchFrom.y, touchFrom.z, grounded, grounded && entity.getY() <= touchFrom.y);
            entity.setDeltaMovement(now);
        }
        // a web's slowdown is the move's, as Entity.move scales the move by it
        Vector3f v = driven.set(state.velocity).mul(slowdown);
        if (groundMode && grounded) {
            hold(standingOn);
            float dx = v.x - pulledVelocity.x, dz = v.z - pulledVelocity.z;
            float reachIt = (float) Math.sqrt(dx * dx + dz * dz) / TICK_SECONDS;
            drive.setMaxForce(mass * Math.max(GROUND_ACCELERATION, reachIt));
            // the joint measures against its base's centre; the point under the feet of a turning base moves otherwise
            drive.setLinearVelocity(
                    v.x + groundVelocity.x - groundCentreVelocity.x,
                    0,
                    v.z + groundVelocity.z - groundCentreVelocity.z);
            if (landed) {
                // came down onto it: the fall ends here, as the move's clip at the floor ends it. Left in the body, the
                // pogo's spring let it on into the floor before it held (UE's walking sets the walking velocity)
                Vector3f now = body.linearVelocity(new Vector3f());
                if (now.y < groundVelocity.y) {
                    body.setLinearVelocity(now.x, groundVelocity.y, now.z);
                }
                // and the move it goes on with goes without it: told it came down still, a slime block bounced it twice
                lastPulled.y = Math.max(lastPulled.y, groundVelocity.y);
            }
            return;
        }
        drive.setMaxForce(0);
        if (stepDown > 0) {
            // down onto the floor its moves came down on, within the tick (UE's walking mode)
            fly(v.x, -stepDown / TICK_SECONDS, v.z);
            return;
        }
        if (!groundMode && grounded) {
            jumpOff(v.y - pulledVelocity.y);
        }
        fly(groundVelocity.x + v.x, groundVelocity.y + v.y, groundVelocity.z + v.z);
    }

    /**
     * In the air at the velocity a mode asks, its own gravity in it: held for the tick, so the move and the velocity it
     * ends with are both the mode's. UE leaves the body's gravity on and takes a step of it off the velocity instead
     * (its air executor); over Box3D's substeps that ends the tick on the mode's velocity but a twentieth of a block off
     * its move, every tick, and a jump half a block too high.
     */
    private void fly(float vx, float vy, float vz) {
        body.setGravityScale(0);
        body.setLinearVelocity(vx, vy, vz);
    }

    @Override
    public void sweep(Vector3f delta, Vector3fc up, SweepResult out) {
        sweep(delta, out);
    }

    /**
     * Off the ground into a mode in the air: going {@code up} faster than it was, the reaction an impulse into a body it
     * stood on (as {@code ChaosCharacterJumpCheck}), and off the ground until it stops rising.
     */
    private void jumpOff(float up) {
        if (up <= 0) {
            releasePogo();
            return;
        }
        Body under = ground.body();
        if (under != null && under.isValid() && under.type() == BodyType.DYNAMIC) {
            Vector3d point = ground.point(new Vector3d());
            under.applyLinearImpulse(0, -mass * up, 0, point.x, point.y, point.z);
        }
        leaveTheGround();
    }

    private void leaveTheGround() {
        releasePogo();
        grounded = false;
        airborne = true;
    }

    /**
     * A shove from outside its own move (a blow, a blast, another entity walking into it): its velocity changed by that
     * much, m/s, as any body in the physics is shoved, and up past {@link #LIFT_OFF_SPEED} off the ground. The drive then
     * meets it with its limited force.
     */
    @Override
    protected void push(float vx, float vy, float vz) {
        if (!isValid()) {
            return;
        }
        body.applyLinearImpulseToCenter(mass * vx, mass * vy, mass * vz);
        if (vy > LIFT_OFF_SPEED) {
            leaveTheGround();
        }
    }

    /**
     * The floor in reach is stood on: the pogo, or with no ground in its reach a velocity down onto it within the tick at
     * the frame's end (UE's walking). Not when it was thrown off the ground: it falls.
     */
    @Override
    public void putDown(float distance, SweepResult out) {
        out.reset();
        if (airborne) {
            return;
        }
        out.moved.set(0, -distance, 0);
        out.onGround = true;
        out.verticalCollision = true;
        cursor.y -= distance;
        cameDown();
    }

    @Override
    public void putDown(float distance, Vector3fc up, SweepResult out) {
        putDown(distance, out);
    }

    @Override
    public void sweepCarry(Vector3f delta, Vector3fc up, @Nullable MovementBase base, SweepResult out) {
        // the joints carry it: nothing is a base of the mover's
        out.reset();
        out.onGround = grounded;
    }

    /** Under where this frame's moves asked so far would have put it, as Unreal's walking looks at the move's end. */
    @Override
    public float floorBelow(float maxDistance) {
        if (!isValid() || airborne) {
            return Float.POSITIVE_INFINITY;
        }
        Vector3d at = body.position(new Vector3d()).add(cursor);
        if (!castFoot(at, hover + maxDistance, probe)) {
            return Float.POSITIVE_INFINITY;
        }
        return (float) Math.max(0, at.y - hover - probe.y());
    }

    @Override
    public float floorBelow(float maxDistance, Vector3fc up) {
        return floorBelow(maxDistance);
    }

    /** From where this frame's moves asked so far would have put it. */
    @Override
    public boolean isFree(Vector3f offset) {
        return looks.isFree(new Vector3f(offset).add((float) cursor.x, (float) cursor.y, (float) cursor.z));
    }

    @Override
    public double x() {
        return entity.getX();
    }

    @Override
    public double y() {
        return entity.getY();
    }

    @Override
    public double z() {
        return entity.getZ();
    }

    @Override
    public float yaw() {
        return looks.yaw();
    }

    @Override
    public float pitch() {
        return looks.pitch();
    }

    @Override
    public float bodyYaw() {
        return looks.bodyYaw();
    }

    @Override
    public void setLookRotation(float yaw, float pitch) {
        looks.setLookRotation(yaw, pitch);
    }

    @Override
    public void setBodyOrientation(float yaw, float pitch, float roll) {
        looks.setBodyOrientation(yaw, pitch, roll);
    }

    @Override
    public void teleportTo(double x, double y, double z) {
        entity.setPos(x, y, z);
        entity.setDeltaMovement(Vec3.ZERO);
        placed.set(x, y, z);
        movedFrom.set(placed);
        if (isValid()) {
            // off whatever it stood on: an instant effect puts it here before the modes run, and what the frame's start
            // found under it is not under it now; held to it at the frame's end, the spring would pull it back there
            releasePogo();
            grounded = false;
            airborne = false;
            standingOn = anchor;
            groundVelocity.zero();
            groundCentreVelocity.zero();
            pulledVelocity.zero();
            lastPulled.zero();
            touchPending = false;
            turnedWith = null;
            cursor.zero();
            stepDown = 0;
            landed = false;
            body.setTransform(x, y + hover, z, UPRIGHT, true);
            body.setLinearVelocity(0, 0, 0);
        }
    }

    @Override
    public boolean teleportResolved(double x, double y, double z) {
        if (!looks.teleportResolved(x, y, z)) {
            return false;
        }
        teleportTo(entity.getX(), entity.getY(), entity.getZ());
        return true;
    }

    @Override
    public boolean fitAfterTurn(Vector3fc was, Vector3fc up) {
        if (!looks.fitAfterTurn(was, up)) {
            return false;
        }
        teleportTo(entity.getX(), entity.getY(), entity.getZ());
        return true;
    }
}
