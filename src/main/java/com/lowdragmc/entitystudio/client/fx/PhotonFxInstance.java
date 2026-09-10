package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.photon.client.fx.FXRuntime;
import com.lowdragmc.photon.client.gameobject.FXObject;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import com.lowdragmc.photon.client.gameobject.RuntimeBinding;
import com.lowdragmc.photon.client.fx.timeline.property.ConfigValueType;
import org.jetbrains.annotations.Nullable;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * <b>One playing FX</b> — a handle on one {@link FXRuntime}, whoever started it.
 *
 * <p>Unreal's equivalent is the {@code UNiagaraComponent} that {@code SpawnSystemAttached} returns
 * and Unity's is a {@code ParticleSystem} in the scene: not the asset, one playback of it. A
 * notify window owns one for as long as the window is open, a component owns at most one at a
 * time, an instant notify owns none (it is registered and plays out), a script's spawn is handed
 * back to the script.
 *
 * <p>The API is exactly what Photon already offers a running FX and nothing invented over it:
 * stop (drain or drop), restart (a fresh emit), a playback rate, an object by name, and the named
 * runtime slots on that object — the same {@code RuntimeValue} layer Photon's own control track
 * writes through, so an authored value is overridden rather than replaced and {@link #clear} hands
 * it back. There is still no <b>seek</b>: Photon's clock only moves forward.
 *
 * <p>⚠️ The rate needed a Photon change and got one ({@link FXRuntime#setRate}, Photon 2.2.6.c):
 * the objects' {@code selfTimeScale} was already there, but the timeline's master clock was
 * {@code localTime++} and ignored it, so a slowed FX ran its particles slowly and its own
 * activator/control/signal clips at full speed. Both halves move together now (doc 27 §9.14).
 *
 * <p>What an <i>author</i> browses — the names of an FX's objects, the slots one of them offers —
 * is asked of the asset rather than of a playback, because an editor row is drawn before anything
 * is playing: {@code FxPickers.objectNames} / {@code FxPickers.slotPaths}.
 *
 * <p><b>Ownership.</b> The particle engine owns the particles and is the only thing that ticks
 * them; this handle owns nothing and goes dead ({@link #isAlive} false) when the runtime finishes,
 * is destroyed, or its engine discards it — a level change, a clear command. {@link LivePhotonFx}
 * keeps the handles of one tree so they can be found again and prunes the dead ones.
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
            // ⚠️ Re-pushed: a restart is a fresh emit, and a runtime that has been re-emitted is
            // back at its authored speed — a Timed Photon FX restarted mid-window would otherwise
            // silently return to 1x
            applyPlayRate();
        }
    }

    /**
     * How fast this playback runs — Photon's {@link FXRuntime#setRate}, which scales the particle
     * simulation <b>and</b> the FX's own timeline. Unreal's equivalent is a Niagara component's
     * {@code SetCustomTimeDilation}, which its Timed Niagara notify sets from the animation's rate.
     *
     * <p>Remembered here as well as pushed down: the runtime may not exist yet (a spawn that
     * resolved to nothing, a test double), and a restart re-emits it at the authored speed.
     */
    @Override
    public void setPlayRate(float rate) {
        playRate = Math.max(0f, rate);
        applyPlayRate();
    }

    @Override
    public float playRate() {
        return playRate;
    }

    /**
     * The rate <b>Photon</b> is holding — the runtime's root time scale, which every object inherits
     * and spends as its per-tick {@code dt}. Negative when there is no runtime to ask.
     *
     * <p>⚠️ Exists for a test, and only because {@link #playRate()} cannot do that job: it answers
     * from this object's own field, so it would read 0.25 whether or not anything downstream ever
     * heard of it. This one is the far side of the bridge.
     */
    public float appliedRate() {
        FXRuntime runtime = executor == null ? null : executor.getRuntime();
        return runtime == null ? -1f : runtime.getRoot().getSelfTimeScale();
    }

    private void applyPlayRate() {
        FXRuntime runtime = executor == null ? null : executor.getRuntime();
        if (runtime != null) {
            runtime.setRate(playRate);
        }
    }

    /** What {@link #setPlayRate} was last given; 1 until something asks otherwise. */
    private float playRate = 1f;

    /** An object of the running FX by the name the author gave it in the FX editor, or null. */
    @Nullable
    public IFXObject object(String name) {
        FXRuntime runtime = executor == null ? null : executor.getRuntime();
        return runtime == null ? null : runtime.findObject(name);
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
    public boolean rootPosition(org.joml.Vector3f dest) {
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
