package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.client.fx.surface.BodySurfaces;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.client.runtime.FirstPersonBody;
import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.DummyWorld;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.FXEffectExecutor;
import com.lowdragmc.photon.client.fx.timeline.Timeline;
import com.lowdragmc.photon.client.fx.timeline.TimelineSection;
import com.lowdragmc.photon.client.gameobject.FXInstanceObject;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import com.lowdragmc.photon.client.gameobject.emitter.IParticleEmitter;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import com.lowdragmc.photon.client.gameobject.light.FogVolumeObject;
import com.lowdragmc.photon.client.gameobject.light.LightObject;
import com.lowdragmc.photon.client.gameobject.particle.IParticle;
import com.lowdragmc.photon.client.gameobject.particle.TileParticle;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Queue;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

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

    private FxAnchor anchor;
    /** Whether {@link #bodyGone} let it play on. */
    private boolean leftBehind;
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
    /** The object it plays on, whose {@link ESObject#visibleDistance} and its parents' hold for it. */
    @Nullable
    private ESObject on;

    @Nullable
    private EffectPerspectiveSettings perspective;
    /** The body the effect is on, whose being looked out of decides which perspective it is in. */
    @Nullable
    private Entity body;

    @Nullable
    private BooleanSupplier shownWhile;
    /** Only a root that was hidden here is ours to show again; anyone else's visibility is left alone. */
    private boolean hiddenHere;

    private final Vector3f boundsCenter = new Vector3f();

    @Nullable
    private PrefabInstance tree;
    /** Where the owner was in the frame that last placed the effect. */
    @Nullable
    private Vec3 ownerPlace;

    private final Vector3f ownerFacing = new Vector3f();

    private final Map<Class<?>, Object> kept = new IdentityHashMap<>();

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
     * The body it was started for is gone, and it comes to its end: dropped at once when {@code forcedDeath}, else as
     * Photon ends what is on an entity, giving off nothing more while what is in the air plays out. One that was not
     * following the body plays on where it is, and is ended so only if it would go on for ever, as Photon ends what an
     * emitter started ({@code ParticleEmitter.releaseSpawnedRuntimes}).
     *
     * <p>Always at once in an editor's preview, whose world is the body's, and while it is held still: nobody is left to
     * let it go on.
     */
    void bodyGone() {
        if (runtime == null) {
            return;
        }
        if (forcedDeath || runtime.getRate() <= 0f || getLevel() instanceof DummyWorld) {
            stop(true);
            return;
        }
        if (follow > 0f) {
            stop(false);
        }
        leftBehind = true;
        anchor = new PlaceAnchor(anchorMatrix, anchor.size());
        shownWhile = hiddenHere ? () -> false : null;
        perspective = null;
        tree = null;
        body = null;
    }

    boolean isLeftBehind() {
        return leftBehind;
    }

    /**
     * Whether it is never over by itself: a timeline of it goes round, its own or that of an effect placed in it, or all
     * of them are done and something of it loops, or never ages, all the same.
     */
    private boolean goesOnForEver() {
        boolean moreToCome = !runtime.timelinePlayer.isFinished();
        if (moreToCome && goesRound(runtime.fxData.timeline())) {
            return true;
        }
        for (IFXObject object : runtime.objects.values()) {
            if (object instanceof FXInstanceObject placed && placed.isTimelinePlaying()) {
                if (goesRound(placed.getTimeline())) {
                    return true;
                }
                moreToCome = true;
            }
        }
        if (moreToCome) {
            return false;
        }
        for (IFXObject object : runtime.objects.values()) {
            if (object.isPlaying() && neverEnds(object)) {
                return true;
            }
        }
        return false;
    }

    private static boolean goesRound(Timeline timeline) {
        for (TimelineSection section : timeline.sections()) {
            if (section.repeat() == TimelineSection.FOREVER || section.then() == TimelineSection.Then.GOTO) {
                return true;
            }
        }
        return false;
    }

    private static boolean neverEnds(IFXObject object) {
        if (object instanceof ParticleEmitter emitter && emitter.hasEnded()) {
            boolean cyclic = emitter.config.getLifetimeMode().cyclic();
            for (Queue<IParticle> particles : emitter.getParticles().values()) {
                for (IParticle particle : particles) {
                    if (particle instanceof TileParticle tile && (cyclic || tile.getLifetime() <= 0f)) {
                        return true;
                    }
                }
            }
            return false;
        }
        return object instanceof IParticleEmitter emitter && emitter.isLooping()
                || object instanceof LightObject light && light.config.isLooping()
                || object instanceof FogVolumeObject fog && fog.config.isLooping();
    }

    public void setTree(@Nullable PrefabInstance tree) {
        this.tree = tree;
    }

    @Nullable
    public PrefabInstance tree() {
        return tree;
    }

    /** What something of the effect keeps for as long as it plays, one of each {@code kind}; made when first asked for. */
    public <T> T keep(Class<T> kind, Supplier<T> make) {
        return kind.cast(kept.computeIfAbsent(kind, key -> make.get()));
    }

    /** Whose effect it is, to Photon: what its particles do not collide with, and whose speed they may start at. */
    @Override
    @Nullable
    public Entity owner() {
        return tree == null ? anchor.entity() : tree.host();
    }

    /**
     * Where {@link #owner} was as the effect was last placed: between two ticks, where a frame draws it. What is measured
     * from the body and put in the effect's own space is measured from here, or it is off by what the body has gone since.
     */
    @Nullable
    public Vec3 ownerPlace() {
        return ownerPlace;
    }

    /** The way {@link #owner} faced then, level and 1 long; of no meaning while {@link #ownerPlace} is null. */
    public Vector3fc ownerFacing() {
        return ownerFacing;
    }

    /**
     * Out of these draw distances, or of how far away {@code on} is seen, the whole effect is hidden and keeps
     * simulating; read every frame.
     */
    public void setDrawDistances(BoundsSettings settings, ESObject on) {
        this.drawDistances = settings;
        this.on = on;
    }

    /**
     * Shown or hidden by perspective (doc 67 §6.3): in first person while {@code body} is looked out of, in third
     * person otherwise; read now and every frame. Null settings for always shown.
     */
    public void setPerspective(@Nullable EffectPerspectiveSettings settings, @Nullable Entity body) {
        this.perspective = settings;
        this.body = body;
        if (runtime != null) {
            showOrHide();
        }
    }

    /** Hidden while {@code shown} says no, and keeps simulating; asked now and every frame. Null for always shown. */
    public void setShownWhile(@Nullable BooleanSupplier shown) {
        this.shownWhile = shown;
        if (runtime != null) {
            showOrHide();
        }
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
        kept.clear();
        leftBehind = false;
        runtime = fx.createRuntime();
        hiddenHere = false;
        float partialTicks = ClientFrames.partialTicks();
        if (anchor.world(anchorMatrix, partialTicks)) {
            // At full weight, whatever follow says: the weight answers "do I keep up from now on", not "where do I
            // begin". Spawning through it lerped an unattached effect back to the runtime root's origin, losing the
            // anchor and the author's offset. Unreal spawns an unattached emitter at the socket too.
            place(runtime.getRoot(), 1f, partialTicks);
        }
        showOrHide();
        runtime.emit(this, BodySurfaces.delayOf(runtime.objects.values(), this, delay));
    }

    /**
     * It begins only now, having been put off since {@link #start}: how large its anchor says it is may not have been
     * known then, and what is given off before the next frame keeps the size it had.
     */
    public void begins() {
        float partialTicks = ClientFrames.partialTicks();
        if (runtime == null || !anchor.world(anchorMatrix, partialTicks)) {
            return;
        }
        if (follow > 0f) {
            place(runtime.getRoot(), 1f, partialTicks);
        } else {
            runtime.getRoot().updateScale(new Vector3f(scale).mul(anchor.size()));
        }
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
        BodySurfaces.tick(fxObject, this);
        if (runtime == null || fxObject != runtime.root) {
            return;
        }
        if (!anchor.alive()) {
            bodyGone();
        } else if (leftBehind && goesOnForEver()) {
            stop(false);
        }
        if (runtimeEnded()) {
            if (leftBehind) {
                stop(false); // what its particles started ends with it
            }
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
        if (runtime != null) {
            if (fxObject == runtime.root) {
                showOrHide();
            } else if (fxObject.transform().parent() == null) {
                // the root of what a sub-emitter spawned: a runtime of its own under this executor, which does not
                // inherit from ours
                fxObject.setSelfVisible(runtime.root.isSelfVisible());
            }
        }
        if (runtime == null || fxObject != runtime.root || follow <= 0f) {
            // let go: the effect keeps whatever transform it had, and Photon carries it on from there
            holding = false;
            return;
        }
        // the frame's poses are worked out on other threads until a reader waits for them, and nothing promises the
        // body was drawn or culled (which wait) before the particles
        ESAnimParallel.await();
        if (!anchor.world(anchorMatrix, partialTicks)) {
            return;
        }
        place(fxObject, follow, partialTicks);
    }

    private void showOrHide() {
        boolean shown = (shownWhile == null || shownWhile.getAsBoolean())
                && withinDrawDistances(runtime.root)
                && isShownInThisPerspective();
        if (!shown || hiddenHere) {
            runtime.root.setSelfVisible(shown);
            hiddenHere = !shown;
        }
    }

    /**
     * By the perspective settings, against whether its body is looked out of. World only: an editor's preview shows
     * every effect, as its viewport draws every renderer.
     */
    public boolean isShownInThisPerspective() {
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
        if (settings == null || on == null || getLevel() != minecraft.level) {
            return true;
        }
        float within = RenderBounds.seenWithin(on, settings, RenderBounds.wholeSeenWithin(body, on.root()));
        if (within == 0f && !settings.cullsByDistance()) {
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
        return RenderBounds.isNearEnough(settings, within, distance, radius);
    }

    /**
     * The offset is in the anchor's frame, the rotation composes onto the anchor's, the scale is the
     * author's — and the whole thing is taken by {@link #follow}, so a half-attached effect sits
     * halfway between where it let go and where the anchor has got to.
     */
    private void place(IFXObject root, float weight, float partialTicks) {
        Entity owner = owner();
        ownerPlace =
                owner == null ? null : owner.getPosition(partialTicks).add(MoverVisualOffset.of(owner, partialTicks));
        if (owner != null) {
            BodySurfaces.facing(this, partialTicks, ownerFacing);
        }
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
        root.updateScale(new Vector3f(scale).mul(anchor.size()));
    }
}
