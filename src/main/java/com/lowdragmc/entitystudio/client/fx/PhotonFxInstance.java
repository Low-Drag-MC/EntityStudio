package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.client.fx.surface.BodySurfaces;
import com.lowdragmc.entitystudio.client.prefab.MeshDrawing;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.runtime.animation.PoseCopy;
import com.lowdragmc.entitystudio.runtime.fx.FirstPersonEffect;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.lowdragmc.photon.client.PhotonParticleManager;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.FXHelper;
import com.lowdragmc.photon.client.fx.FXRuntime;
import com.lowdragmc.photon.client.fx.timeline.AnimatedPropertyType;
import com.lowdragmc.photon.client.fx.timeline.property.ColorPropertyType;
import com.lowdragmc.photon.client.fx.timeline.property.ConfigValueType;
import com.lowdragmc.photon.client.gameobject.FXObject;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import com.lowdragmc.photon.client.gameobject.RuntimeBinding;
import com.lowdragmc.photon.client.gameobject.emitter.data.model.DynamicMeshSource;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction3;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.color.HDRConstantColor;
import com.lowdragmc.photon.client.gameobject.emitter.data.shape.MeshData;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleRendererSetting;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * One playing FX — a handle on one {@link FXRuntime}, whoever started it.
 *
 * <p>Unreal's equivalent is the {@code UNiagaraComponent} that {@code SpawnSystemAttached} returns, Unity's a
 * {@code ParticleSystem} in the scene: not the asset, one playback of it. A notify window owns one for as long as the
 * window is open, a component owns at most one at a time, an instant notify owns none (it is registered and plays
 * out), a script's spawn is handed back to the script.
 *
 * <p>The API is what Photon already offers a running FX and nothing invented over it: stop (drain or drop), restart
 * (a fresh emit), a playback rate, an object by name, and the named runtime slots on that object — the
 * {@code RuntimeValue} layer Photon's own control track writes through, so an authored value is overridden rather
 * than replaced and {@link #clear} hands it back. There is no seek: Photon's clock only moves forward.
 *
 * <p>The rate needed a Photon change ({@link FXRuntime#setRate}): the timeline's master clock ignored the objects'
 * {@code selfTimeScale}, so a slowed FX ran its particles slowly and its own activator / control / signal clips at
 * full speed. Both halves move together now (doc 27 §9.14).
 *
 * <p>What an author browses (an FX's object names, the properties one offers) is asked of the asset rather than of a
 * playback, because an editor row is drawn before anything plays: {@link FxPickers#objectNames} /
 * {@link FxPropertyTypes#paths}.
 *
 * <p>The particle engine owns the particles and is the only thing that ticks them; this handle owns nothing and goes
 * dead ({@link #isAlive} false) when the runtime finishes, is destroyed, or its engine discards it (a level change, a
 * clear command). {@link LivePhotonFx} keeps the handles of one tree and prunes the dead ones.
 */
public final class PhotonFxInstance implements FxHandle {

    @Nullable
    private final PhotonFxExecutor executor;

    private final PhotonFxSource source;
    // a stand-in for tests, which have no particle engine: what "alive" and "stop" mean is supplied
    @Nullable
    private final BooleanSupplier aliveProbe;

    @Nullable
    private final Consumer<Boolean> stopper;

    public PhotonFxInstance(PhotonFxExecutor executor, PhotonFxSource source) {
        this.executor = executor;
        this.source = source;
        this.aliveProbe = null;
        this.stopper = null;
    }

    /** A handle with no FX behind it — what a registry test registers. */
    PhotonFxInstance(PhotonFxSource source, BooleanSupplier alive, Consumer<Boolean> stop) {
        this.executor = null;
        this.source = source;
        this.aliveProbe = alive;
        this.stopper = stop;
    }

    public PhotonFxSource source() {
        return source;
    }

    @Nullable
    public FxAnchor anchor() {
        return executor == null ? null : executor.anchor();
    }

    /** Whether the runtime exists and has not ended — finished, destroyed, or discarded by its engine. */
    @Override
    public boolean isAlive() {
        if (executor != null) {
            return executor.isRunning();
        }
        return aliveProbe != null && aliveProbe.getAsBoolean();
    }

    /**
     * Whether its FX has been saved or reloaded since it started, so that it still shows the old one. On the render
     * thread, and only worth asking once {@link FXHelper#generation} has moved: the FX is loaded again to answer.
     */
    public boolean isSuperseded() {
        return executor != null && isSuperseded(executor.getFx());
    }

    static boolean isSuperseded(FX fx) {
        ResourceLocation id = fx.getFxLocation();
        FX now = id == null ? null : FXHelper.getFX(id);
        return now != null && now != fx;
    }

    /** The FX as it was when this started; null on a test double. */
    @Nullable
    FX fx() {
        return executor == null ? null : executor.getFx();
    }

    /** Holds it to an FX player's draw distances ({@link PhotonFxExecutor#setDrawDistances}). Nothing on a test double. */
    public void setDrawDistances(BoundsSettings settings, ESObject on) {
        if (executor != null) {
            executor.setDrawDistances(settings, on);
        }
    }

    /**
     * Holds it to an FX player's perspective settings, for the body it is on ({@link PhotonFxExecutor#setPerspective}).
     * Nothing on a test double.
     */
    public void setPerspective(@Nullable EffectPerspectiveSettings settings, @Nullable Entity body) {
        if (executor != null) {
            executor.setPerspective(settings, body);
        }
    }

    @Override
    public void setFirstPerson(FirstPersonEffect shown) {
        if (executor != null) {
            EffectPerspectiveSettings settings = new EffectPerspectiveSettings();
            settings.firstPerson = shown;
            executor.setPerspective(settings, executor.owner());
        }
    }

    /** Hides it while {@code shown} says no ({@link PhotonFxExecutor#setShownWhile}). Nothing on a test double. */
    public void setShownWhile(@Nullable BooleanSupplier shown) {
        if (executor != null) {
            executor.setShownWhile(shown);
        }
    }

    /**
     * How much of the anchor's movement this effect takes from now on, {@code [0, 1]} — what a Timed
     * Effect pushes every tick from its Attached curve. Nothing on a test double.
     */
    public void setFollow(float weight) {
        if (executor != null) {
            executor.setFollow(weight);
        }
    }

    /** Stops it: {@code force} drops what is visible at once, otherwise what is in the air drains. */
    @Override
    public void stop(boolean force) {
        if (executor != null) {
            executor.stop(force);
        } else if (stopper != null) {
            stopper.accept(force);
        }
    }

    @Override
    public void setForcedDeath(boolean forced) {
        if (executor != null) {
            executor.setForcedDeath(forced);
        }
    }

    void bodyGone() {
        if (executor != null) {
            executor.bodyGone();
        } else {
            stop(false);
        }
    }

    /**
     * Drops what is playing and emits the FX again from its start — the same anchor, offset and scale. Nothing once its
     * body is gone.
     */
    @Override
    public void restart() {
        if (executor != null && !executor.isLeftBehind()) {
            executor.stop(true);
            executor.start();
            // re-pushed: a re-emitted runtime is back at its authored speed, so a Timed Photon FX restarted
            // mid-window would otherwise silently return to 1x
            applyPlayRate();
        }
    }

    /**
     * Restarts the FX with its randomness seeded, so the same seed draws the same picture. For a moment rebuilt with
     * {@link #advance} again and again, which should not be a new draw each time; a world's own effects are never
     * seeded.
     */
    public void restartSeeded(long seed) {
        if (executor != null) {
            executor.setRandomSeed(seed);
            restart();
        }
    }

    /**
     * Runs this one FX on by {@code ticks} now, to put an effect some way through its life. Photon's clock only moves
     * forward, so a moment is reached by restarting and running up to it; Photon's {@code SceneView.simulateTo} does
     * this for a whole scene, this does it for one effect without running the world's others along.
     *
     * <p>Ticking the runtime's objects covers the whole FX, since an emitter ticks what it emitted. Runs at the play
     * rate: one held still ({@link #setPlayRate} 0) goes nowhere.
     *
     * <p>Sub-emitters are not run on: each is a runtime of its own handed straight to the engine, so the ones begun on
     * the way are all left new at the end. Needs Photon to report what a runtime spawned (doc 69 §15.4).
     *
     * @param before run ahead of each tick with its index from 0, for what must be written as the FX goes (a particle
     *               takes its colour and speed at the tick it is emitted); null for nothing
     */
    public void advance(int ticks, @Nullable IntConsumer before) {
        FXRuntime runtime = executor == null ? null : executor.getRuntime();
        if (runtime == null || ticks <= 0) {
            return;
        }
        List<IFXObject> objects = new ArrayList<>();
        // Silence the FX timeline's sounds and signals on the way, as Photon's seek does (SceneView.simulateTo); a
        // signal run over while silenced is not fired late.
        runtime.timelinePlayer.setAudioDispatch(false);
        runtime.timelinePlayer.setSignalDispatch(false);
        BodySurfaces.beginCatchUp(executor);
        try {
            for (int tick = 0; tick < ticks && executor.isRunning(); tick++) {
                if (before != null) {
                    before.accept(tick);
                }
                // as Photon's seek: unseen ticks skip visual-only work, the last two run in full
                PhotonParticleManager.setFastSimulation(tick < ticks - 2);
                // copied each tick: an object's tick may add to the runtime's objects (an FX nested in this one)
                objects.clear();
                objects.addAll(runtime.objects.values());
                for (IFXObject object : objects) {
                    if (object instanceof FXObject particle) {
                        particle.tick();
                    }
                }
            }
        } finally {
            BodySurfaces.endCatchUp();
            PhotonParticleManager.setFastSimulation(false);
            // back on: an FX playing in a world is always live
            runtime.timelinePlayer.setAudioDispatch(true);
            runtime.timelinePlayer.setSignalDispatch(true);
        }
    }

    /**
     * How fast this playback runs — Photon's {@link FXRuntime#setRate}, which scales the particle simulation and the
     * FX's own timeline. Unreal's equivalent is a Niagara component's {@code SetCustomTimeDilation}, which its Timed
     * Niagara notify sets from the animation's rate.
     *
     * <p>Remembered here as well as pushed down: the runtime may not exist yet (a spawn that resolved to nothing, a
     * test double), and a restart re-emits it at the authored speed.
     */
    @Override
    public void setPlayRate(float rate) {
        playRate = Math.max(0f, rate);
        applyPlayRate();
    }

    private void applyPlayRate() {
        FXRuntime runtime = executor == null ? null : executor.getRuntime();
        if (runtime != null) {
            runtime.setRate(playRate);
        }
    }

    /** What {@link #setPlayRate} was last given; 1 until something asks otherwise. */
    private float playRate = 1f;

    /**
     * An object of the running FX by the name the author gave it in the FX editor, or null.
     *
     * <p>Never the runtime's own root. {@code FXRuntime} adds a synthetic {@code EmptyFXObject} named {@code "root"}
     * ahead of the authored ones and {@code findObject} walks them in order, so an object its author named
     * {@code root} would resolve to the synthetic one — the object the anchor drives every frame
     * ({@code PhotonFxExecutor.place}), which a transform animation would fight. Only authored objects are
     * addressable, which is also the rule the author asked for: the animation system reaches children, not the body
     * it hangs off.
     */
    @Nullable
    public IFXObject object(String name) {
        FXRuntime runtime = executor == null ? null : executor.getRuntime();
        if (runtime == null) {
            return null;
        }
        for (IFXObject candidate : runtime.findObjects(name)) {
            if (candidate != runtime.root) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Overrides one of {@code object}'s runtime slots — {@code path} is the same dotted key the FX
     * timeline's control track uses ({@code "physics.friction"}); the slots an object kind offers
     * are its type's {@code runtimeBindings()}. False when there is no such object or slot, or it cannot hold the value;
     * {@link #clear} takes an override off, not a null.
     */
    @Override
    public boolean set(String object, String path, Object value) {
        RuntimeBinding binding = binding(object, path);
        if (binding == null) {
            return false;
        }
        Object held = coerce(binding.type, value);
        if (held == null) {
            return false;
        }
        binding.slot(target(object)).setRaw(held);
        return true;
    }

    /**
     * Drives a whole property from sampled channel values — an FX notify's property animation (doc 27 §10), through
     * Photon's own applier rather than a second guess at its types.
     *
     * <p>The property is found in the object kind's {@code animatableProperties()} — the list Photon's timeline
     * offers, keyed by the same {@code path()} — and applied by it: {@code transform.*} writes the object's local
     * transform, {@code config.*} builds the slot's effective value ({@code NumberFunction} for a function slot, an
     * {@code Integer} for an int one, three channels for a vector) and writes it into the {@code RuntimeValue}
     * override layer, never into the authored config.
     *
     * <p>A colour, which Photon does not keyframe in channels ({@link FxPropertyTypes}), arrives as its drive's
     * ({@code FxColorDrive}) colour function sampled where the window has got to, and is written as a static colour
     * through {@code ColorPropertyType}'s own door, the {@code RuntimeValue<NumberFunction>} slot its gradient writes —
     * as Photon does for a moment of its own gradient ({@code ColorAnimatedProperty.sampleFunction}).
     *
     * <p>Photon's list, not a lookup of our own: building a {@code ConfigPropertyType} from the binding reads like the
     * obvious shortcut for {@code config.} paths, but it throws from its first apply on a colour slot. Nor through
     * {@link #set}, which takes an already-typed value and only coerces a single number.
     */
    @Override
    public boolean drive(String object, String property, float[] values, int channels) {
        FXObject target = target(object);
        if (target == null || values == null || values.length < channels) {
            return false;
        }
        AnimatedPropertyType type = FxPropertyTypes.find(target.getFXObjectType(), property);
        if (type == null) {
            return false;
        }
        // a colour takes four channels or five (an HDR colour's intensity). Which arrives is the author's choice of
        // colour function rather than the slot's, so both are accepted; a plain colour in an HDR slot means intensity 1
        if (type instanceof ColorPropertyType color) {
            if (channels != FxPropertyTypes.COLOR_CHANNELS && channels != FxPropertyTypes.HDR_COLOR_CHANNELS) {
                return false;
            }
            color.applyFunction(target, colorOf(values, channels));
            return true;
        }
        // exactly, not at least: the cells past a drive's own channels belong to another drive of the
        // same window, so a two-channel drive let through to a three-channel property would follow
        // its curves on x and y and something unrelated on z
        if (type.channelCount() != channels) {
            return false;
        }
        type.apply(target, values);
        return true;
    }

    /**
     * The four or five channels of a colour drive as the function Photon writes into a colour slot.
     *
     * <p>Five is HDR: Photon keeps such a colour as a base plus a multiplier, and an
     * {@link HDRConstantColor} is what its own gradient writes for one moment. Four is plain ARGB.
     */
    private static NumberFunction colorOf(float[] values, int channels) {
        HDRColor color = new HDRColor(
                clamp01(values[0]),
                clamp01(values[1]),
                clamp01(values[2]),
                clamp01(values[3]),
                channels > FxPropertyTypes.COLOR_CHANNELS ? Math.max(0f, values[FxPropertyTypes.COLOR_CHANNELS]) : 1f);
        return channels > FxPropertyTypes.COLOR_CHANNELS
                ? new HDRConstantColor(color)
                : NumberFunction.color(color.toARGB());
    }

    /**
     * Clamped, because what is on the far side is a byte. An HDR colour arrives split into a colour and an intensity
     * ({@code HDRColor.fromPremultiplied}), and a component past its ends (an HDR function written into a plain slot, a
     * drive built by an addon) would wrap rather than saturate: 1.2 alpha would come out transparent.
     */
    private static float clamp01(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    /**
     * A number arriving for a slot is given the slot's own type: a script's float into an int slot or into a function
     * slot (a beam's {@code width}, a particle's {@code startSize}) would otherwise sit in the slot as a Float and fail
     * the first read, which for a function slot is in the middle of a frame.
     *
     * @return what the slot holds then; null when it can hold no number, as a colour slot cannot
     */
    @Nullable
    static Object coerce(ConfigValueType type, Object value) {
        if (!(value instanceof Number number)) {
            return value;
        }
        return switch (type) {
            case INT -> number.intValue();
            case FLOAT -> number.floatValue();
            case BOOL -> number.floatValue() != 0f;
            case NUMBER_FUNCTION -> NumberFunction.constant(number);
            case NUMBER_FUNCTION3 -> new NumberFunction3(number, number, number);
            case COLOR -> null;
            // a kind of slot newer than this
            default -> value;
        };
    }

    @Override
    public boolean copyPose(String emitter, @Nullable ESTarget body) {
        ESObject object = body == null ? null : body.targetObject();
        return object != null && copyPose(emitter, object, null) != null;
    }

    /**
     * {@link #copyPose(String, ESTarget)}, with the bones of a moment that has passed when {@code posedAt} is given
     * (an editor's replay of an effect fired earlier on its timeline, {@code PreviewFxScrub}).
     *
     * @return what the emitter draws now; null when nothing was copied
     */
    @Nullable
    public PoseCopy copyPose(String emitter, ESObject body, @Nullable BoneLocator posedAt) {
        List<PoseCopy> copied = copyPose(List.of(emitter), body, posedAt);
        return copied.isEmpty() ? null : copied.get(0);
    }

    /**
     * The body's pose into each of {@code emitters} that draws a model: the body skinned once, and one mesh shared by
     * the emitters that draw in the same frame.
     *
     * <p>Each copy is laid out in the frame a particle born now at its emitter's origin draws in, not turned and at
     * size 1: its simulation space's turn and scale, at the emitter's place. For the usual local space that is the
     * emitter itself; for a world-space one it is the world's axes there, since such a particle does not turn with its
     * emitter. Both frames are measured from the emitter's place: far from the level's zero the two float matrices
     * would each lose more than the copy's whole size before they were put together.
     *
     * @param posedAt the bones of another moment, as a locator answers them (the level's); null for as they stand
     * @return what each emitter that took the pose draws now, in the order asked; empty when none did, or the body is
     *     in no tree (it stands nowhere to be copied from)
     */
    public List<PoseCopy> copyPose(List<String> emitters, ESObject body, @Nullable BoneLocator posedAt) {
        List<ParticleEmitter> targets = new ArrayList<>();
        for (String name : emitters) {
            if (name != null
                    && object(name) instanceof ParticleEmitter particles
                    && particles.runtime().renderer.getRenderMode() == ParticleRendererSetting.Mode.Model) {
                targets.add(particles);
            }
        }
        PrefabInstance tree = body.tree();
        if (targets.isEmpty() || tree == null) {
            return List.of();
        }
        // the frame's pose may still be on the animation workers; a notify or a script can ask before it is joined
        ESAnimParallel.await();
        float partialTicks = ClientFrames.partialTicks();
        // the tree measured from where it stands, as a locator's answers are about to be
        Vec3 origin = tree.levelOrigin(partialTicks);
        Matrix4f treeToLevel = tree.hostToWorld(new Matrix4f(), partialTicks, origin.x, origin.y, origin.z);
        BoneLocator inTree = posedAt == null
                ? null
                : PoseCopy.inTree(posedAt, treeToLevel, partialTicks, origin.x, origin.y, origin.z);
        PoseCopy pose = PoseCopy.of(body, inTree, MeshDrawing::drawsSection);
        if (pose.isEmpty()) {
            return List.of();
        }
        List<PoseCopy> copied = new ArrayList<>(targets.size());
        List<Matrix4f> frames = new ArrayList<>();
        List<PoseCopy> laidOut = new ArrayList<>();
        // one source per frame, not one per emitter: the source resolves the mesh Photon draws, so two sources over
        // one copy would still be two meshes, two render passes and two uploads
        List<DynamicMeshSource> sources = new ArrayList<>();
        for (ParticleEmitter particles : targets) {
            Vector3f at = particles.getEffectiveEmitterToWorld().getTranslation(new Vector3f());
            Matrix4f treeFromThere = new Matrix4f()
                    .translation((float) (origin.x - at.x), (float) (origin.y - at.y), (float) (origin.z - at.z))
                    .mul(treeToLevel);
            Matrix4f drawnIn =
                    new Matrix4f().rotation(particles.getSimSpaceRotation()).scale(particles.getSimSpaceScale());
            Matrix4f treeToTarget = drawnIn.invert(new Matrix4f()).mul(treeFromThere);
            int same = frames.indexOf(treeToTarget);
            if (same < 0) {
                same = frames.size();
                frames.add(treeToTarget);
                // Photon draws the particle by drawnIn and does not turn its faces for a mirror
                PoseCopy laid = pose.in(treeToTarget, drawnIn);
                laidOut.add(laid);
                sources.add(new DynamicMeshSource(new FrozenPoseMesh(laid)));
            }
            copied.add(laidOut.get(same));
            particles.runtime().renderer.model.set(new MeshData(sources.get(same)));
        }
        return copied;
    }

    /** Where the FX's root stands right now — where the anchor last put it; false before it plays. */
    public boolean rootPosition(Vector3f dest) {
        FXRuntime runtime = executor == null ? null : executor.getRuntime();
        if (runtime == null) {
            return false;
        }
        dest.set(runtime.root.transform().position());
        return true;
    }

    /** The slot's kind, or null for no such slot. */
    @Nullable
    public ConfigValueType slotType(String object, String path) {
        RuntimeBinding binding = binding(object, path);
        return binding == null ? null : binding.type;
    }

    /** What the slot reads right now — the override if one is set, else the authored value; null for no such slot. */
    @Nullable
    public Object slotValue(String object, String path) {
        RuntimeBinding binding = binding(object, path);
        return binding == null ? null : binding.slot(target(object)).get();
    }

    /** Hands the slot back to its authored value. */
    @Override
    public boolean clear(String object, String path) {
        RuntimeBinding binding = binding(object, path);
        if (binding == null) {
            return false;
        }
        binding.slot(target(object)).clear();
        return true;
    }

    @Nullable
    private FXObject target(String object) {
        return object(object) instanceof FXObject fxObject ? fxObject : null;
    }

    @Nullable
    private RuntimeBinding binding(String object, String path) {
        FXObject target = target(object);
        return target == null ? null : target.getFXObjectType().resolveRuntimeBinding(target, path);
    }

    @Override
    public String toString() {
        return "PhotonFxInstance(" + source + (isAlive() ? ", alive" : ", dead") + ")";
    }
}
