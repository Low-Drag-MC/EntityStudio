package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.FXEffectExecutor;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Plays a Photon FX at an {@link EffectAnchor}, with an offset, a rotation and a scale in the
 * anchor's frame, and follows the anchor every frame while {@code attached}.
 *
 * <p>Photon's {@code EntityEffectExecutor} is welded to an entity's eye position; this one asks an
 * anchor instead, so one executor serves a bone in the world, a bone in an editor preview (which
 * has no entity at all), an object of the tree, or the body's centre. Nothing in Photon needed
 * changing for it: {@link FXEffectExecutor} is public and abstract, and the root object's
 * {@code updatePos} / {@code updateRotation} are the whole of the attachment — every other object
 * of the FX hangs under the root and inherits through Photon's own transform hierarchy, the same
 * way {@code timeScale()} and {@code isActive()} do.
 *
 * <p>Photon calls {@link #updateFXObjectTick} once per tick and {@link #updateFXObjectFrame} once
 * per rendered frame for every object of the FX ({@code FXObject.java:266/300}); both are answered
 * for the root alone. The frame callback runs after the body's pose for that frame has been
 * evaluated ({@code ESFrameDriver} runs in {@code RenderLivingEvent.Pre}; particles are drawn after
 * entities), so an attached effect reads the pose being drawn.
 *
 * <p>Not entered in {@code EntityEffectExecutor.CACHE}: that map is cleared by a mixin on level
 * change and de-duplicates by FX, and neither is wanted for a notify that may legitimately fire
 * the same effect twice in a swing.
 */
public final class AnchoredEffectExecutor extends FXEffectExecutor {

    private final EffectAnchor anchor;
    private final boolean attached;
    private final Matrix4f anchorMatrix = new Matrix4f();
    private final Vector3f position = new Vector3f();
    private final Quaternionf orientation = new Quaternionf();
    /** Set by {@link #setRandomSeed}; null means the level's own random, which is what a world uses. */
    @Nullable
    private RandomSource random;

    /**
     * @param anchor   what the effect hangs from
     * @param attached whether to follow the anchor after spawning, or leave the effect where it spawned
     */
    public AnchoredEffectExecutor(FX fx, Level level, EffectAnchor anchor, boolean attached) {
        super(fx, level);
        this.anchor = anchor;
        this.attached = attached;
    }

    public EffectAnchor anchor() {
        return anchor;
    }

    /**
     * Starts this effect's randomness from {@code seed} instead of the level's.
     *
     * <p>Photon seeds every object of the FX from the executor's random source
     * ({@code FXObject.setEffect}), so this is the whole of "the same effect twice" — what an editor
     * needs to scrub a timeline back and forth and see one picture rather than a new draw each time.
     * A world never sets one: there, two swings that look identical is the complaint.
     *
     * <p>Call before {@link #start()}; the seeding happens as the runtime is emitted.
     */
    public void setRandomSeed(long seed) {
        this.random = RandomSource.create(seed);
    }

    @Override
    public RandomSource getRandomSource() {
        return random != null ? random : getLevel().random;
    }

    @Override
    public void start() {
        resetFinishedNotification();
        runtime = fx.createRuntime();
        if (anchor.world(anchorMatrix, ClientFrames.partialTicks())) {
            place(runtime.getRoot());
        }
        runtime.emit(this, delay);
    }

    /** Stops the effect — {@code force} drops what is visible at once, otherwise it drains. */
    public void stop(boolean force) {
        if (runtime != null) {
            runtime.destroy(force);
        }
    }

    /** Whether the runtime exists and has not ended — finished, destroyed, or discarded by its engine. */
    public boolean isRunning() {
        return runtime != null && !runtimeEnded();
    }

    @Override
    public void updateFXObjectTick(IFXObject fxObject) {
        if (runtime == null || fxObject != runtime.root) {
            return;
        }
        if (!anchor.alive()) {
            // the body is gone: as Unreal's attached component goes with its actor
            runtime.destroy(forcedDeath);
            notifyFinished();
        } else if (runtimeEnded()) {
            notifyFinished();
        }
    }

    /**
     * Photon's per-frame callback, with the frame's own partial ticks — which the anchor needs:
     * the body is drawn interpolated between ticks, and an effect placed at the tick's position
     * stutters at the tick rate while the body glides.
     */
    @Override
    public void updateFXObjectFrame(IFXObject fxObject, float partialTicks) {
        if (attached && runtime != null && fxObject == runtime.root && anchor.world(anchorMatrix, partialTicks)) {
            place(fxObject);
        }
    }

    /** The offset is in the anchor's frame, the rotation composes onto the anchor's, the scale is the author's. */
    private void place(IFXObject root) {
        anchorMatrix.transformPosition(offset, position);
        anchorMatrix.getNormalizedRotation(orientation).mul(rotation);
        root.updatePos(new Vector3f(position));
        root.updateRotation(new Quaternionf(orientation));
        root.updateScale(new Vector3f(scale));
    }
}
