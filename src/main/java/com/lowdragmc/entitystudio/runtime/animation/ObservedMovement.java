package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementView;
import net.minecraft.world.entity.Entity;
import org.joml.Vector3f;

/**
 * A mover an entity does not have, recovered from where it is observed to be.
 *
 * <p><b>The same shape as a real one on purpose.</b> It is a {@link CharacterMovementView}, so
 * everything that reads movement reads one kind of thing and the estimate is not a second code path
 * with its own branch at every call site. What it cannot know it says so about rather than guessing:
 * {@link #modeId()} is empty and {@link #maxSpeed()} is zero, because no amount of watching a
 * position tells you which mode something is in or how fast it is allowed to go.
 *
 * <p>The estimate is worth describing, and so is what it used to be. A client entity does not move
 * on a frame: {@code clientLerpStep} moves it exactly once per tick, so a per-frame delta is a run
 * of zeros punctuated by a jump, and differencing it measures the frame rate rather than the speed —
 * it read 0.5 for something genuinely moving at 4.
 *
 * <p>The first fix for that was a quarter-second accumulation window, which removed the zeros by
 * being far longer than any of them. It also put the answer <b>a quarter to half a second late</b>:
 * the window has to fill before it reports at all, and the low-pass behind it took as long again. In
 * steady state that is exact and invisible; at every start, stop and turn — which is precisely where
 * locomotion blending is judged — it is wrong for ten to fourteen ticks.
 *
 * <p>What it should have been is sampling on the <b>tick</b>, where the movement happens. One tick of
 * latency, no window, and the low-pass only has to smooth the unevenness of the interpolation rather
 * than a step between windows. Unreal never estimates at all — {@code FRepMovement} carries a
 * velocity — which is what {@code MovementRole.SIMULATED} now does for anything that has a mover.
 * This is what is left for an entity that genuinely has none: a vanilla mob wearing a prefab, moved
 * by its own AI.
 */
public final class ObservedMovement implements CharacterMovementView {

    /** Ticks per second, because everything downstream is per second and a tick is not. */
    private static final float TICK_RATE = 20f;

    /**
     * How fast the smoothed speed chases the sampled one, per second.
     *
     * <p>A time constant of a twentieth of a second — one tick. Enough to take the unevenness out of
     * the interpolation, short enough that it is not what anyone would call late. It was a fifth of
     * this, because it had to hide the step between quarter-second windows.
     */
    private static final float SMOOTHING_RATE = 20f;

    private final Entity entity;

    private double lastX, lastY, lastZ;
    private boolean sampled;
    private final Vector3f estimated = new Vector3f();
    private float smoothedSpeed;

    public ObservedMovement(Entity entity) {
        this.entity = entity;
    }

    /**
     * Samples the position. <b>Once per tick, and only per tick.</b>
     *
     * <p>The entity moves exactly once a tick, so this is the only rate at which a difference means
     * anything: sampled on the frame it reads zero two frames in three and a jump on the third, and
     * sampled over a window it reads a quarter of a second ago.
     */
    public void sampleOnTick() {
        if (!sampled) {
            lastX = entity.getX();
            lastY = entity.getY();
            lastZ = entity.getZ();
            sampled = true;
            return;
        }
        estimated.set((float) ((entity.getX() - lastX) * TICK_RATE),
                (float) ((entity.getY() - lastY) * TICK_RATE),
                (float) ((entity.getZ() - lastZ) * TICK_RATE));
        lastX = entity.getX();
        lastY = entity.getY();
        lastZ = entity.getZ();
    }

    /**
     * Smooths what was sampled, for display. Per frame, and presentation only — nothing decided by
     * the simulation may depend on it.
     */
    public void smooth(float dt) {
        float horizontal = (float) Math.sqrt(estimated.x * estimated.x + estimated.z * estimated.z);
        smoothedSpeed += (horizontal - smoothedSpeed) * Math.min(1f, dt * SMOOTHING_RATE);
    }

    // ---- MovementView ----

    @Override
    public Vector3f velocity(Vector3f dest) {
        return dest.set(estimated);
    }

    @Override
    public float horizontalSpeed() {
        return smoothedSpeed;
    }

    @Override
    public float verticalSpeed() {
        return estimated.y;
    }

    /** Empty, and it has to be: watching a position cannot tell you which mode produced it. */
    @Override
    public String modeId() {
        return "";
    }

    /** Zero for the same reason. A ceiling is a property of a simulation, not of a trajectory. */
    @Override
    public float maxSpeed() {
        return 0f;
    }

    @Override
    public float yaw() {
        return entity.getYRot();
    }

    @Override
    public float pitch() {
        return entity.getXRot();
    }

    /**
     * The body's own facing, so an aim offset computed from the difference comes out at zero.
     *
     * <p>Nothing is steering this — that is the whole premise — so reporting anything else would be
     * inventing a controller.
     */
    @Override
    public float controlYaw() {
        return entity.getYRot();
    }

    @Override
    public float controlPitch() {
        return entity.getXRot();
    }

    /** Nothing here is predicted, so nothing here is ever rolled back. */
    @Override
    public int rollbackEpoch() {
        return 0;
    }

    // ---- CharacterMovementView ----
    //
    // Answered from what vanilla already knows about the entity rather than from the estimate,
    // wherever vanilla knows: `onGround` is a fact the server sent, and guessing it from a vertical
    // difference would be worse than the answer already in hand.

    @Override
    public boolean isGrounded() {
        return entity.onGround();
    }

    @Override
    public boolean isFalling() {
        return !entity.onGround() && estimated.y < -0.1f;
    }

    /**
     * Vanilla's {@code isSwimming} rather than {@code isInWater}: the former is "actually swimming"
     * and the latter is true of anything standing in a puddle.
     */
    @Override
    public boolean isSwimming() {
        return entity.isSwimming();
    }

    /** Straight up. There is no floor query behind an estimate. */
    @Override
    public Vector3f groundNormal(Vector3f dest) {
        return dest.set(0f, 1f, 0f);
    }
}
