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
 * Plays a Photon FX at an {@link FxAnchor}, with an offset, a rotation and a scale in the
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
public final class PhotonFxExecutor extends FXEffectExecutor {

    private final FxAnchor anchor;
    /**
     * How much of the anchor's movement the effect takes, this frame — 1 follows it exactly, 0 leaves
     * it where it is, and between the two it sits proportionally between the place it let go of and
     * the place the anchor has reached.
     *
     * <p>A number rather than a flag because a Timed Effect drives it from a curve over its window:
     * "attached for the first third of the swing, then let go" is a thing an author wants to say, and
     * a ramp between the two is a thing they want to be able to say smoothly. Whoever spawns the
     * effect sets it once (see the boolean constructor) and may keep setting it.
     */
    private float follow;
    /** Where the effect was the last frame it was fully attached — what a partial follow blends from. */
    private final Vector3f released = new Vector3f();
    private final Quaternionf releasedOrientation = new Quaternionf();
    private boolean holding;
    private final Matrix4f anchorMatrix = new Matrix4f();
    private final Vector3f position = new Vector3f();
    private final Quaternionf orientation = new Quaternionf();
    /** Set by {@link #setRandomSeed}; null means the level's own random, which is what a world uses. */
    @Nullable
    private RandomSource random;
    /** The draw distances it is held to — its FX player's ({@link #setDrawDistances}); null for none. */
    @Nullable
    private com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings drawDistances;
    /** Whether its draw distances hid it: the only time its root's visibility is ours to give back */
    private boolean hiddenByDistance;
    private final Vector3f boundsCenter = new Vector3f();

    /**
     * @param anchor   what the effect hangs from
     * @param attached whether to follow the anchor after spawning, or leave the effect where it spawned
     */
    public PhotonFxExecutor(FX fx, Level level, FxAnchor anchor, boolean attached) {
        super(fx, level);
        this.anchor = anchor;
        this.follow = attached ? 1f : 0f;
    }

    /**
     * How much of the anchor's movement to take from now on, clamped to {@code [0, 1]}.
     *
     * <p>Called every tick by a Timed Effect whose Attached is a curve. Going below 1 remembers where
     * the effect is at that moment, so the blend has something to come back from; reaching 1 again
     * hands it back to the anchor outright.
     */
    public void setFollow(float weight) {
        this.follow = Math.max(0f, Math.min(1f, weight));
    }

    public FxAnchor anchor() {
        return anchor;
    }

    /**
     * Holds the effect to {@code settings}' draw distances from now on — Unreal's {@code LDMaxDrawDistance} and
     * {@code MinDrawDistance} on the Niagara component it plays from (doc 62 §7): out of them it is hidden, as a whole, and
     * goes on simulating. Read every frame, so a change to them shows at once; null for none.
     */
    public void setDrawDistances(@Nullable com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings settings) {
        this.drawDistances = settings;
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
        hiddenByDistance = false;
        if (anchor.world(anchorMatrix, ClientFrames.partialTicks())) {
            // ⚠️⚠️ At FULL weight, whatever {@link #follow} says: the weight answers "do I keep up
            // from now on", not "where do I begin". Spawning through it lerped an unattached effect
            // back to the runtime root's origin, taking the anchor and the author's offset with it.
            // Unreal spawns an unattached emitter at the socket too; following is all attaching buys.
            place(runtime.getRoot(), 1f);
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
        if (runtime != null && fxObject == runtime.root && drawDistances != null) {
            boolean within = withinDrawDistances(fxObject);
            if (!within || hiddenByDistance) {
                fxObject.setSelfVisible(within);
                hiddenByDistance = !within;
            }
        }
        if (runtime == null || fxObject != runtime.root || follow <= 0f) {
            // let go: the effect keeps whatever transform it had, and Photon carries it on from there
            holding = false;
            return;
        }
        if (!anchor.world(anchorMatrix, partialTicks)) {
            return;
        }
        place(fxObject, follow);
    }

    /**
     * Whether the effect is within its draw distances of the camera, as {@code RenderBounds.drawn} has a renderer: measured
     * to the ball round its own box when it has one, in the effect's frame — where it plays when it has not. Only in the
     * world: an editor's preview has a camera of its own this cannot see, and an effect there is not held to them, where
     * every other renderer is (doc 62 §9) — its gizmo draws the spheres they end at instead.
     */
    private boolean withinDrawDistances(IFXObject root) {
        com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings settings = drawDistances;
        net.minecraft.client.Minecraft minecraft = net.minecraft.client.Minecraft.getInstance();
        if (settings == null || !settings.cullsByDistance() || getLevel() != minecraft.level) {
            return true;
        }
        double radius = 0;
        if (settings.useCustomBounds) {
            root.transform().localToWorldMatrix().transformPosition(settings.customCenter, boundsCenter);
            radius = settings.customSize.length() / 2 * Math.max(0f, settings.boundsScale);
        } else {
            boundsCenter.set(root.transform().position());
        }
        net.minecraft.world.phys.Vec3 eye = minecraft.gameRenderer.getMainCamera().getPosition();
        double distance = Math.sqrt(eye.distanceToSqr(boundsCenter.x, boundsCenter.y, boundsCenter.z));
        return settings.drawnAt(Math.max(0, distance - radius), distance + radius,
                net.minecraft.world.entity.Entity.getViewScale());
    }

    /**
     * The offset is in the anchor's frame, the rotation composes onto the anchor's, the scale is the
     * author's — and the whole thing is taken by {@link #follow}, so a half-attached effect sits
     * halfway between where it let go and where the anchor has got to.
     */
    private void place(IFXObject root, float weight) {
        anchorMatrix.transformPosition(offset, position);
        anchorMatrix.getNormalizedRotation(orientation).mul(rotation);
        if (weight < 1f) {
            if (!holding) {
                // the first frame of a partial follow: remember where it is, or the blend would have
                // nothing to come from and would snap to the anchor
                released.set(root.transform().localPosition());
                releasedOrientation.set(root.transform().localRotation());
                holding = true;
            }
            position.set(released).lerp(position, weight);
            orientation.set(releasedOrientation.slerp(orientation, weight, new Quaternionf()));
        } else {
            holding = false;
        }
        root.updatePos(new Vector3f(position));
        root.updateRotation(new Quaternionf(orientation));
        root.updateScale(new Vector3f(scale));
    }
}
