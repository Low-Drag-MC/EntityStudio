package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.FxInstance;
import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.core.notify.CurveReader;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.notify.PlacedNotify;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.notify.ConfiguredStateNotify;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>Timed Effect</b> — Unreal's {@code UAnimNotifyState_TimedParticleEffect} /
 * {@code TimedNiagaraEffect} ({@code AnimNotifyState_TimedParticleEffect.cpp:18-65}): the effect
 * is spawned when the window opens and stopped when it closes. {@code destroyAtEnd} is Unreal's
 * {@code bDestroyAtEnd}: off lets what is already in the air drain ({@code DeactivateSystem}), on
 * removes it at once ({@code DestroyComponent}). A window cut short — the animation stopped, the
 * preview rewound — closes the same way.
 *
 * <p><b>Advanced</b> is Unreal's {@code TimedNiagaraEffectAdvanced}
 * ({@code AnimNotifyState_TimedNiagaraEffect.cpp:177-262}): every tick the window's normalized
 * progress — {@code elapsed / duration}, forward or reversed — and any named curves of the pose
 * are written into runtime slots of the FX, the same {@code RuntimeValue} layer Photon's own
 * control track writes. Unreal names a Niagara user parameter; here a slot is an object of the FX
 * and one of its dotted keys ({@link FxHandle#set}). The window does not stretch the FX: the FX runs
 * at its own pace, the window bounds it and tells it how far along it is.
 *
 * <p>The {@link Running} state — the {@link FxInstance} and the seconds elapsed — is the window's,
 * returned from {@link #begin} and handed back to {@link #end}. Nothing is kept on the notify,
 * which every body playing the clip shares; the body's {@code LiveEffects} holds the instance too,
 * under the notify's name, for anything that asks.
 */
public final class TimedEffectNotify extends ConfiguredStateNotify<TimedEffectNotify.Running> implements PlaysEffect {

    public static final String ID = "es:timed_effect";
    public static final NotifyType<TimedEffectNotify> TYPE = NotifyTypes.register(
            NotifyType.builder(ID, NotifyKind.STATE, TimedEffectNotify::new).color(0xFF9B7BFF).build());

    /** How the window's progress reaches the FX — Unreal's {@code ENiagaraAnimNotifyProgressType}. */
    public enum Progress {
        NONE,
        FORWARD,
        REVERSE
    }

    /** One curve of the pose forwarded into one slot of the FX — Unreal's {@code FCurveParameterPair}. */
    public record CurveBinding(String curve, String object, String path) {
        public CurveBinding {
            curve = curve == null ? "" : curve;
            object = object == null ? "" : object;
            path = path == null ? "" : path;
        }
    }

    /** What an open window holds: its playback, and how long it has been open by the dispatch clock. */
    public static final class Running {
        public final FxInstance instance;
        float elapsed;

        Running(FxInstance instance) {
            this.instance = instance;
        }
    }

    @Persisted
    private String effect = "";

    @Configurable(name = "es.notify.bone", tips = "es.notify.bone.tips")
    private BoneName bone = BoneName.EMPTY;

    @Configurable(name = "es.notify.location_offset", tips = "es.notify.location_offset.tips")
    private Vector3f locationOffset = new Vector3f();

    @Configurable(name = "es.notify.rotation_offset", tips = "es.notify.rotation_offset.tips")
    private Vector3f rotationOffset = new Vector3f();

    @Configurable(name = "es.notify.scale")
    private Vector3f scale = new Vector3f(1f, 1f, 1f);

    @Configurable(name = "es.notify.attached", tips = "es.notify.attached.tips")
    private boolean attached = true;

    @Configurable(name = "es.notify.destroy_at_end", tips = "es.notify.destroy_at_end.tips")
    private boolean destroyAtEnd = false;

    /** Editor only, 0 = a fresh one every time — see {@link PlaysEffect#editorSeed()}. */
    @Configurable(name = "es.notify.editor_seed", tips = "es.notify.editor_seed.tips")
    private int editorSeed = 0;

    // ---- advanced: drawn by hand under their own fold, not by the parser
    @Persisted
    private Progress progress = Progress.NONE;
    @Persisted
    private String progressObject = "";
    @Persisted
    private String progressPath = "";
    @Persisted
    private String[] curveNames = new String[0];
    @Persisted
    private String[] curveObjects = new String[0];
    @Persisted
    private String[] curvePaths = new String[0];

    public TimedEffectNotify() {
    }

    public TimedEffectNotify(String effect) {
        setEffect(effect);
    }

    @Override
    public String effect() {
        return effect;
    }

    public void setEffect(String effect) {
        this.effect = effect == null ? "" : effect;
    }

    @Override
    public String bone() {
        return bone.name();
    }

    @Override
    public void setBone(String bone) {
        this.bone = BoneName.of(bone);
    }

    @Override
    public boolean attached() {
        return attached;
    }

    public void setAttached(boolean attached) {
        this.attached = attached;
    }

    @Override
    public int editorSeed() {
        return editorSeed;
    }

    public void setEditorSeed(int editorSeed) {
        this.editorSeed = editorSeed;
    }

    public void setDestroyAtEnd(boolean destroyAtEnd) {
        this.destroyAtEnd = destroyAtEnd;
    }

    @Override
    public Vector3f locationOffset() {
        return locationOffset;
    }

    @Override
    public Vector3f rotationOffset() {
        return rotationOffset;
    }

    @Override
    public Vector3f scale() {
        return scale;
    }

    @Override
    public void setLocationOffset(Vector3f offset) {
        locationOffset.set(offset);
    }

    @Override
    public void setRotationOffset(Vector3f degrees) {
        rotationOffset.set(degrees);
    }

    @Override
    public void setScale(Vector3f scale) {
        this.scale.set(scale);
    }

    // ---- advanced

    public Progress progress() {
        return progress;
    }

    public void setProgress(Progress progress) {
        this.progress = progress == null ? Progress.NONE : progress;
    }

    public String progressObject() {
        return progressObject;
    }

    public String progressPath() {
        return progressPath;
    }

    /** Where the progress goes: an object of the FX and one of its numeric slots. */
    public void setProgressTarget(String object, String path) {
        this.progressObject = object == null ? "" : object;
        this.progressPath = path == null ? "" : path;
    }

    public List<CurveBinding> curves() {
        List<CurveBinding> bindings = new ArrayList<>(curveNames.length);
        for (int i = 0; i < curveNames.length; i++) {
            bindings.add(new CurveBinding(curveNames[i],
                    i < curveObjects.length ? curveObjects[i] : "",
                    i < curvePaths.length ? curvePaths[i] : ""));
        }
        return bindings;
    }

    public void setCurves(List<CurveBinding> bindings) {
        curveNames = new String[bindings.size()];
        curveObjects = new String[bindings.size()];
        curvePaths = new String[bindings.size()];
        for (int i = 0; i < bindings.size(); i++) {
            CurveBinding binding = bindings.get(i);
            curveNames[i] = binding.curve();
            curveObjects[i] = binding.object();
            curvePaths[i] = binding.path();
        }
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    @Override
    public String label() {
        return FxPickers.labelOf(effect);
    }

    // ---- inspector

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        FxPickers.addEffectPicker(father, "es.notify.effect", () -> effect, this::setEffect);
        ConfiguratorParser.createConfigurators(father, this);
        father.addConfigurator(advancedRows());
    }

    /** Persona's Advanced fold on the Niagara notify: the progress parameter and the curve pairs. */
    private Configurator advancedRows() {
        ConfiguratorGroup group = new ConfiguratorGroup("es.notify.advanced_effect", true);
        SelectorConfigurator<Progress> mode = new SelectorConfigurator<>("es.notify.progress",
                () -> progress, this::setProgress, Progress.NONE, false, List.of(Progress.values()),
                value -> value.name().charAt(0) + value.name().substring(1).toLowerCase(Locale.ROOT));
        mode.setTips(net.minecraft.network.chat.Component.translatable("es.notify.progress.tips"));
        group.addConfigurator(mode);
        FxPickers.addObjectPicker(group, "es.notify.progress_object", () -> effect,
                () -> progressObject, value -> progressObject = value);
        // FLOAT only, both here and on a curve row: what these rows write is a fraction, and an INT
        // slot offered one turns a 0..1 ramp into a step function that reads as an FX that ignores
        // the window (doc 27 §9.5)
        FxPickers.addSlotPicker(group, "es.notify.progress_slot", () -> effect, () -> progressObject,
                FxPickers.FLOAT_ONLY, () -> progressPath, value -> progressPath = value);
        group.addConfigurator(curveRows());
        return group;
    }

    private Configurator curveRows() {
        ArrayConfiguratorGroup<CurveBinding> rows = new ArrayConfiguratorGroup<>("es.notify.curves", true,
                this::curves, this::curveRow, false);
        rows.setAddDefault(() -> new CurveBinding("", "", ""));
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        rows.setCanReorder(true);
        rows.setOnUpdate(bindings -> setCurves(List.copyOf(bindings)));
        rows.addButton.setId("es_notify_curve_add");
        rows.removeButton.setId("es_notify_curve_remove");
        return rows;
    }

    private Configurator curveRow(Supplier<CurveBinding> get, Consumer<CurveBinding> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.setCanCollapse(false);
        StringConfigurator curve = new StringConfigurator("es.notify.curve_name",
                () -> get.get().curve(), value -> set.accept(new CurveBinding(value, get.get().object(), get.get().path())),
                "", false);
        curve.textField.setId("es_notify_curve_name");
        curve.setTips(net.minecraft.network.chat.Component.translatable("es.notify.curve_name.tips"));
        row.addConfigurator(curve);
        FxPickers.addObjectPicker(row, "es.notify.curve_object", () -> effect,
                () -> get.get().object(), value -> set.accept(new CurveBinding(get.get().curve(), value, get.get().path())));
        FxPickers.addSlotPicker(row, "es.notify.curve_slot", () -> effect, () -> get.get().object(),
                FxPickers.FLOAT_ONLY,
                () -> get.get().path(), value -> set.accept(new CurveBinding(get.get().curve(), get.get().object(), value)));
        return row;
    }

    // ---- the window

    @Override
    @Nullable
    public Running begin(NotifyContext ctx) {
        FxInstance instance = EffectNotifies.spawn(ctx, this);
        if (instance == null) {
            return null;
        }
        Running running = new Running(instance);
        push(running, ctx);
        return running;
    }

    /** Unreal's {@code NotifyTick}: the elapsed time advances by the frame, and the slots are written. */
    @Override
    public void tick(NotifyContext ctx, @Nullable Running running) {
        if (running == null) {
            return;
        }
        running.elapsed += Math.max(0f, ctx.fire().frameDelta());
        push(running, ctx);
    }

    @Override
    public void end(NotifyContext ctx, @Nullable Running running) {
        if (running != null) {
            running.instance.stop(destroyAtEnd);
        }
    }

    private void push(Running running, NotifyContext ctx) {
        pushBindings(running.instance, running.elapsed, ctx.event().duration(), ctx.env().curves());
    }

    /**
     * Writes what is bound: the window's progress into its slot, each named curve into its own.
     * A curve the pose has not got ({@code NaN}) is left alone, as Unreal's
     * {@code GetCurveValue} returning false leaves the parameter alone.
     */
    void pushBindings(FxHandle fx, float elapsed, float duration, CurveReader curves) {
        if (progress != Progress.NONE && !progressPath.isEmpty()) {
            fx.set(progressObject, progressPath, progressAt(elapsed, duration, progress));
        }
        for (int i = 0; i < curveNames.length; i++) {
            String name = curveNames[i];
            String path = i < curvePaths.length ? curvePaths[i] : "";
            if (name.isEmpty() || path.isEmpty()) {
                continue;
            }
            float value = curves.curve(name);
            if (!Float.isNaN(value)) {
                fx.set(i < curveObjects.length ? curveObjects[i] : "", path, value);
            }
        }
    }

    /** {@code elapsed / duration} clamped to {@code [0, 1]}, reversed when asked — Unreal's {@code GetNotifyProgress}. */
    static float progressAt(float elapsed, float duration, Progress mode) {
        float progress = Math.max(0f, Math.min(1f, elapsed / Math.max(duration, 1e-6f)));
        return mode == Progress.REVERSE ? 1f - progress : progress;
    }
}
