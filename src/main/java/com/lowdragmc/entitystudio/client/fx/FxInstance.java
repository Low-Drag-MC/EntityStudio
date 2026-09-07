package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.FXRuntime;
import com.lowdragmc.photon.client.gameobject.FXObject;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import com.lowdragmc.photon.client.gameobject.RuntimeBinding;
import com.lowdragmc.photon.client.fx.timeline.property.ConfigValueType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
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
 * stop (drain or drop), restart (a fresh emit), the objects by name, and the named runtime slots
 * on those objects — the same {@code RuntimeValue} layer Photon's own control track writes
 * through, so an authored value is overridden rather than replaced and {@link #clear} hands it
 * back. There is no seek and no playback rate: Photon's timeline clock is one tick per tick
 * ({@code TimelinePlayer.tick}) and a rate would have to be added there first (doc 27 §9.5).
 *
 * <p><b>Ownership.</b> The particle engine owns the particles and is the only thing that ticks
 * them; this handle owns nothing and goes dead ({@link #isAlive} false) when the runtime finishes,
 * is destroyed, or its engine discards it — a level change, a clear command. {@link LiveEffects}
 * keeps the handles of one tree so they can be found again and prunes the dead ones.
 */
public final class FxInstance implements FxHandle {

    @Nullable
    private final AnchoredEffectExecutor executor;
    private final EffectSource source;
    // a stand-in for tests, which have no particle engine: what "alive" and "stop" mean is supplied
    @Nullable
    private final BooleanSupplier aliveProbe;
    @Nullable
    private final Consumer<Boolean> stopper;

    public FxInstance(AnchoredEffectExecutor executor, EffectSource source) {
        this.executor = executor;
        this.source = source;
        this.aliveProbe = null;
        this.stopper = null;
    }

    /** A handle with no FX behind it — what a registry test registers. */
    FxInstance(EffectSource source, BooleanSupplier alive, Consumer<Boolean> stop) {
        this.executor = null;
        this.source = source;
        this.aliveProbe = alive;
        this.stopper = stop;
    }

    public EffectSource source() {
        return source;
    }

    @Nullable
    public EffectAnchor anchor() {
        return executor == null ? null : executor.anchor();
    }

    @Nullable
    public FX fx() {
        return executor == null ? null : executor.getFx();
    }

    /** Whether the runtime exists and has not ended — finished, destroyed, or discarded by its engine. */
    @Override
    public boolean isAlive() {
        if (executor != null) {
            return executor.isRunning();
        }
        return aliveProbe != null && aliveProbe.getAsBoolean();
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
        }
    }

    /** The FX timeline's length in ticks, once it is playing; 0 before that or for an empty timeline. */
    @Override
    public int durationTicks() {
        FXRuntime runtime = executor == null ? null : executor.getRuntime();
        return runtime == null ? 0 : (int) runtime.timelinePlayer.getDuration();
    }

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

    /** The names of the running FX's objects, in the order the FX editor lists them; empty before it plays. */
    public List<String> objectNames() {
        FXRuntime runtime = executor == null ? null : executor.getRuntime();
        if (runtime == null) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (IFXObject object : runtime.objects.values()) {
            names.add(object.name());
        }
        return names;
    }

    /** The runtime slots {@code object}'s kind offers, as the dotted keys {@link #set} takes; empty for no such object. */
    public List<String> slotPaths(String object) {
        FXObject target = target(object);
        if (target == null) {
            return List.of();
        }
        List<String> paths = new ArrayList<>();
        for (RuntimeBinding binding : target.getFXObjectType().runtimeBindings()) {
            paths.add(binding.path);
        }
        return paths;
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

    /** Runs once when the runtime ends — finished, destroyed, or discarded. */
    public void onFinished(Runnable action) {
        if (executor != null) {
            executor.setOnFinished(runtime -> action.run());
        }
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
        return "FxInstance(" + source + (isAlive() ? ", alive" : ", dead") + ")";
    }
}
