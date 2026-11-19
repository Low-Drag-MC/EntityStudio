package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.lowdragmc.photon.client.PhotonParticleManager;
import com.lowdragmc.photon.client.fx.FXRuntime;
import com.lowdragmc.photon.client.fx.timeline.AnimatedPropertyType;
import com.lowdragmc.photon.client.fx.timeline.property.ColorPropertyType;
import com.lowdragmc.photon.client.fx.timeline.property.ConfigValueType;
import com.lowdragmc.photon.client.gameobject.FXObject;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import com.lowdragmc.photon.client.gameobject.RuntimeBinding;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.color.HDRConstantColor;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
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

    /** Holds it to an FX player's draw distances ({@link PhotonFxExecutor#setDrawDistances}). Nothing on a test double. */
    public void setDrawDistances(@Nullable BoundsSettings settings) {
        if (executor != null) {
            executor.setDrawDistances(settings);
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

    /** Drops what is playing and emits the FX again from its start — the same anchor, offset and scale. */
    @Override
    public void restart() {
        if (executor != null) {
            executor.stop(true);
            executor.start();
            // re-pushed: a re-emitted runtime is back at its authored speed, so a Timed Photon FX restarted
            // mid-window would otherwise silently return to 1x
            applyPlayRate();
        }
    }

    /**
     * Emits the FX again from its start with its randomness begun from {@code seed}: the same picture each time it is
     * asked for with the same seed. For a moment being put back together ({@link #advance}), which is looked at again
     * and again and should not be a new draw each time; a world's own effects are never seeded.
     */
    public void restartSeeded(long seed) {
        if (executor != null) {
            executor.setRandomSeed(seed);
            restart();
        }
    }

    /**
     * Runs this one FX on by {@code ticks} now, without waiting for the game to: how an effect that should already be
     * some way through its life is put there. Photon's clock only moves forward, so a moment is reached by emitting
     * again and running up to it — its own timeline does the same for a dragged playhead ({@code SceneView.simulateTo})
     * for a whole scene at once; this is that for one effect among a world's others, which must not be run on with it.
     *
     * <p>Every object of an FX is a particle the engine ticks, and an emitter ticks what it has emitted itself, so
     * ticking the runtime's objects is the FX's own particles. At the rate the playback is set to: one held still
     * ({@link #setPlayRate} 0) goes nowhere.
     *
     * <p>Not what its particles spawn as effects of their own (Photon's sub-emitters): each of those is a runtime of
     * its own, handed straight to the engine and known to nothing here, so the ones begun on the way are all left new
     * at the end, at once. Running them on too needs Photon to say what a runtime has spawned (doc 69 §15.4).
     *
     * @param before run ahead of each tick with its number from 0, for what has to be written as the FX goes rather
     *               than once it is there (a particle takes its colour and speed at the tick it is emitted); null for
     *               nothing
     */
    public void advance(int ticks, @Nullable IntConsumer before) {
        FXRuntime runtime = executor == null ? null : executor.getRuntime();
        if (runtime == null || ticks <= 0) {
            return;
        }
        List<IFXObject> objects = new ArrayList<>();
        // What the FX's own timeline would be heard and told of on the way is not: a sound each clip run over, every
        // signal of the stretch at once. Photon's seek silences both (SceneView.simulateTo), and a signal run over
        // while silenced is not fired late.
        runtime.timelinePlayer.setAudioDispatch(false);
        runtime.timelinePlayer.setSignalDispatch(false);
        try {
            for (int tick = 0; tick < ticks && executor.isRunning(); tick++) {
                if (before != null) {
                    before.accept(tick);
                }
                // Photon's own seek: the ticks nobody sees skip what is only looked at, the last two run in full
                PhotonParticleManager.setFastSimulation(tick < ticks - 2);
                // a copy, taken each tick: an object's tick may add to the runtime's own (an FX placed inside this one)
                objects.clear();
                objects.addAll(runtime.objects.values());
                for (IFXObject object : objects) {
                    if (object instanceof FXObject particle) {
                        particle.tick();
                    }
                }
            }
        } finally {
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
     * are its type's {@code runtimeBindings()}. False when there is no such object or slot.
     */
    @Override
    public boolean set(String object, String path, Object value) {
        RuntimeBinding binding = binding(object, path);
        if (binding == null) {
            return false;
        }
        binding.slot(target(object)).setRaw(coerce(binding.type, value));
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
     * {@link #set}, which takes an already-typed value and only coerces numbers: a function slot handed a float would
     * hold the wrong type and fail its first read.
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
     * A number arriving for a slot is given the slot's own numeric type: a script's float into an
     * int slot would otherwise sit in the slot as a Float and fail the first read.
     */
    private static Object coerce(ConfigValueType type, Object value) {
        if (!(value instanceof Number number)) {
            return value;
        }
        return switch (type) {
            case INT -> number.intValue();
            case FLOAT -> number.floatValue();
            case BOOL -> number.floatValue() != 0f;
            default -> value;
        };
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
