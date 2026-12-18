package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.client.runtime.FirstPersonBody;
import com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.photon.client.PhotonParticleManager;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.FXEffectExecutor;
import com.lowdragmc.photon.client.fx.ParticleTickHost;
import com.lowdragmc.photon.client.fx.VanillaParticleHost;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import net.minecraft.client.Minecraft;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Plays a Photon FX at an {@link FxAnchor}, with an offset, a rotation and a scale in the
 * anchor's frame, and follows the anchor every frame while {@code attached}.
 *
 * <p>Photon's {@code EntityEffectExecutor} is welded to an entity's eye position; this one asks an anchor instead, so
 * one executor serves a bone in the world, a bone in an editor preview (which has no entity), an object of the tree,
 * or the body itself. {@link FXEffectExecutor} is public and abstract, and the root object's {@code updatePos} /
 * {@code updateRotation} are the whole of the attachment: every other object of the FX hangs under the root and
 * inherits through Photon's own transform hierarchy, as it does {@code timeScale()} and {@code isActive()}.
 *
 * <p>Photon calls {@link #updateFXObjectTick} once per tick and {@link #updateFXObjectFrame} once per rendered frame
 * for every object of the FX ({@code FXObject}); both are answered for the root alone. The frame callback runs after
 * the body's pose for that frame has been evaluated ({@code ESFrameDriver} runs in {@code RenderFrameEvent.Pre},
 * before the frame is drawn), so an attached effect reads the pose being drawn.
 *
 * <p>Not entered in {@code EntityEffectExecutor.CACHE}: that map is cleared by a mixin on level change and
 * de-duplicates by FX, and neither is wanted for a notify that may legitimately fire the same effect twice in a
 * swing.
 */
public final class PhotonFxExecutor extends FXEffectExecutor {

    private final FxAnchor anchor;
    /**
     * How much of the anchor's movement the effect takes this frame: 1 follows it exactly, 0 leaves it where it is,
     * and between the two it sits proportionally between where it let go and where the anchor has reached.
     *
     * <p>A number rather than a flag because a Timed Effect drives it from a curve over its window ("attached for the
     * first third of the swing, then let go", with a ramp between). Whoever spawns the effect sets it once (the
     * boolean constructor) and may keep setting it.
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

    @Nullable
    private BoundsSettings drawDistances;

    @Nullable
    private EffectPerspectiveSettings perspective;
    /** The body the effect is on, whose being looked out of decides which perspective it is in. */
    @Nullable
    private Entity body;
    /**
     * Only a root the draw distances or the perspective hid is ours to show again; anyone else's visibility is left
     * alone.
     */
    private boolean hiddenHere;

    private final Vector3f boundsCenter = new Vector3f();
    /**
     * The anchor as the last few frames drew it, for a trail sampling between them ({@link #sampleRootPose}). Made by
     * the first ask: an effect whose trails sample by the tick never asks, and keeps nothing and works out nothing.
     */
    @Nullable
    private AnchorPoses poses;

    private final Vector3d poseOrigin = new Vector3d();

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
        if (follow < 1f && poses != null) {
            // the frames while it is not on the anchor are not kept, and none from before may be blended across them
            poses.clear();
        }
    }

    public FxAnchor anchor() {
        return anchor;
    }

    /** Out of these draw distances the whole effect is hidden and keeps simulating; read every frame. Null for none. */
    public void setDrawDistances(@Nullable BoundsSettings settings) {
        this.drawDistances = settings;
    }

    /**
     * Shown or hidden by perspective (doc 67 §6.3): in first person while {@code body} is looked out of, in third
     * person otherwise; read every frame. Null settings for always shown.
     */
    public void setPerspective(@Nullable EffectPerspectiveSettings settings, @Nullable Entity body) {
        this.perspective = settings;
        this.body = body;
    }

    /**
     * Starts this effect's randomness from {@code seed} instead of the level's. Photon seeds every object of the FX
     * from the executor's random source ({@code FXObject.setEffect}), so this is the whole of "the same effect twice":
     * what an editor needs to scrub a timeline and see one picture rather than a new draw each time. A world never
     * sets one: there, two swings that look identical is the complaint.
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
        hiddenHere = false;
        if (poses != null) {
            poses.clear();
        }
        if (anchor.world(anchorMatrix, ClientFrames.partialTicks())) {
            // At full weight, whatever follow says: the weight answers "do I keep up from now on", not "where do I
            // begin". Spawning through it lerped an unattached effect back to the runtime root's origin, losing the
            // anchor and the author's offset. Unreal spawns an unattached emitter at the socket too.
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
        // what the frame is about to draw is posed on other threads until a reader waits for it; the anchor reads it
        ESAnimParallel.await();
        if (runtime != null
                && fxObject == runtime.root
                && (drawDistances != null || perspective != null || hiddenHere)) {
            boolean shown = withinDrawDistances(fxObject) && shownInThisPerspective();
            if (!shown || hiddenHere) {
                fxObject.setSelfVisible(shown);
                hiddenHere = !shown;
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
        if (poses != null && follow >= 1f) {
            record(poses, partialTicks);
        }
    }

    /**
     * Where the root was or will be at {@code partialTicks}, for a trail sampling faster than the tick: a frame's own
     * pose, and between two frames a blend of the two along the joints ({@link AnchorPoses}), so a fast swing leaves an
     * arc rather than a line from frame to frame. Not answered where the blend cannot tell which way a joint turned.
     *
     * <p>Answered only while the effect follows its anchor in full: one let go stays where it is, which the trail
     * already knows, and a part follow is a smoothing of no real pose. Nothing past the newest frame drawn: the tick
     * asks for the moment it ends, which the frame after it reaches and no frame has yet, and a guess at it (carrying
     * the last frame's speed on) overshoots exactly where a swing stops on a hit. Answered false, the trail holds the
     * newest pose there and picks up the arc from the next frame.
     *
     * <p>Asked between this executor's own frame callback and the next, from the tick or from the frame, and by a frame
     * before the callback: what is drawn now is then kept first, at the partial ticks Photon draws it with.
     *
     * <p>Worked out measured from the frame's own origin near the anchor and moved there in doubles, so far from the
     * level's zero the answer is as precise as a float position there can be.
     */
    @Override
    public boolean sampleRootPose(IFXObject root, float partialTicks, Vector3f position, Quaternionf rotation) {
        if (runtime == null || root != runtime.root || follow < 1f) {
            return false;
        }
        AnchorPoses poses = this.poses;
        if (poses == null) {
            poses = this.poses = new AnchorPoses();
        }
        if (FrameTime.tickInProgress() == FrameTime.NO_TICK) {
            record(poses, drawnPartialTicks());
        }
        Matrix4f at = poses.at(clock(partialTicks), poseOrigin);
        if (at == null) {
            return false;
        }
        FxAnchor.place(at, offset, this.rotation, position, rotation);
        position.set((float) (poseOrigin.x + position.x), (float) (poseOrigin.y + position.y), (float)
                (poseOrigin.z + position.z));
        return true;
    }

    private void record(AnchorPoses poses, float partialTicks) {
        // a frame's poses are being worked out on other threads until the first reader waits for them
        ESAnimParallel.await();
        poses.record(anchor, ESFrameDriver.drawnFrame(), clock(partialTicks), partialTicks);
    }

    /**
     * The partial ticks this frame is drawn with where the effect plays: the frame's own, but a paused particle manager
     * (an editor's preview) draws every frame at the tick.
     */
    private float drawnPartialTicks() {
        ParticleTickHost host = runtime == null ? null : runtime.getHost();
        return host instanceof PhotonParticleManager manager && !manager.isPlaying() ? 0f : ClientFrames.partialTicks();
    }

    /** {@code partialTicks} on the clock of the host the effect plays in: its tick count, then the part of a tick. */
    private double clock(float partialTicks) {
        ParticleTickHost host = runtime == null ? null : runtime.getHost();
        return (host == null ? VanillaParticleHost.INSTANCE : host).tickCount() + (double) partialTicks;
    }

    /**
     * By the perspective settings, against whether its body is looked out of. World only: an editor's preview shows
     * every effect, as its viewport draws every renderer.
     */
    private boolean shownInThisPerspective() {
        return perspective == null
                || getLevel() != Minecraft.getInstance().level
                || perspective.shown(FirstPersonBody.isLookedOutOf(body));
    }

    /**
     * As {@code RenderBounds.drawn} measures a renderer: to the ball round its custom box (in the effect's frame), else to
     * where it plays. World only: an editor preview's camera is not visible from here (doc 62 §9).
     */
    private boolean withinDrawDistances(IFXObject root) {
        BoundsSettings settings = drawDistances;
        Minecraft minecraft = Minecraft.getInstance();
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
        Vec3 eye = minecraft.gameRenderer.getMainCamera().getPosition();
        double distance = Math.sqrt(eye.distanceToSqr(boundsCenter.x, boundsCenter.y, boundsCenter.z));
        return settings.drawnAt(Math.max(0, distance - radius), distance + radius, Entity.getViewScale());
    }

    /**
     * The offset is in the anchor's frame, the rotation composes onto the anchor's, the scale is the
     * author's — and the whole thing is taken by {@link #follow}, so a half-attached effect sits
     * halfway between where it let go and where the anchor has got to.
     */
    private void place(IFXObject root, float weight) {
        FxAnchor.place(anchorMatrix, offset, rotation, position, orientation);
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
