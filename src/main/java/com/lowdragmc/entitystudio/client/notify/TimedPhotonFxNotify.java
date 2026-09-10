package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.core.notify.CurveReader;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.notify.ConfiguredStateNotify;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.Constant;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunctionConfig;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.curve.Curve;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.curve.CurveConfig;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>Timed Photon FX</b> — Unreal's {@code UAnimNotifyState_TimedParticleEffect} /
 * {@code TimedNiagaraEffect} ({@code AnimNotifyState_TimedParticleEffect.cpp:18-65}): the FX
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
 * <p>The {@link Running} state — the {@link PhotonFxInstance} and the seconds elapsed — is the window's,
 * returned from {@link #begin} and handed back to {@link #end}. Nothing is kept on the notify,
 * which every body playing the clip shares; the body's {@code LivePhotonFx} holds the instance too,
 * under the notify's name, for anything that asks.
 */
public final class TimedPhotonFxNotify extends ConfiguredStateNotify<TimedPhotonFxNotify.Running> implements PlaysPhotonFx {

    public static final String ID = "es:timed_photon_fx";
    public static final NotifyType<TimedPhotonFxNotify> TYPE = NotifyTypes.register(
            NotifyType.builder(ID, NotifyKind.STATE, TimedPhotonFxNotify::new).color(0xFF9B7BFF).build());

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
        public final PhotonFxInstance instance;
        float elapsed;

        Running(PhotonFxInstance instance) {
            this.instance = instance;
        }
    }

    @Persisted
    private String fx = "";

    @Configurable(name = "es.notify.bone", tips = "es.notify.bone.tips")
    private BoneName bone = BoneName.EMPTY;

    @Configurable(name = "es.notify.location_offset", tips = "es.notify.location_offset.tips")
    private Vector3f locationOffset = new Vector3f();

    @Configurable(name = "es.notify.rotation_offset", tips = "es.notify.rotation_offset.tips")
    private Vector3f rotationOffset = new Vector3f();

    @Configurable(name = "es.notify.scale")
    private Vector3f scale = new Vector3f(1f, 1f, 1f);

    /**
     * How much of the bone's movement the effect takes, <b>over the window</b> — a number, not a
     * flag: Constant 1 follows the bone for the whole window (what a Timed Photon FX did before this
     * and still does by default), Constant 0 fires and forgets, and a Curve says which part of the
     * window is attached and which is not.
     *
     * <p>⚠️ Photon's own {@code NumberFunction}, with Photon's own editor — a sword trail that lets
     * go halfway through a swing is the same shape of authoring as every emitter value in the FX
     * this notify plays, and the curve widget is already written. {@code x} is the window's progress
     * {@code [0, 1]}; {@code y} is the follow weight, and between 0 and 1 the effect sits
     * proportionally between where it let go and where the bone has reached.
     */
    /**
     * ⚠️ Null is "follow it, plainly" — the default, and deliberately not {@code constant(1)}.
     * Photon's {@code NumberFunction} interface holds a {@code Codec} built from a Minecraft registry
     * in its static initialiser, so touching the type at all outside a running game throws: writing
     * the default as a constant took every headless test that saves a Timed Photon FX down with it.
     */
    @Nullable
    @Configurable(name = "es.notify.attached", tips = "es.notify.attached.tips", persisted = false)
    @NumberFunctionConfig(
            types = {Constant.class, Curve.class},
            min = 0f, max = 1f, defaultValue = 1.0f,
            curveConfig = @CurveConfig(bound = {0, 1}, xAxis = "window", yAxis = "attached"))
    private NumberFunction attach;

    @Configurable(name = "es.notify.destroy_at_end", tips = "es.notify.destroy_at_end.tips")
    private boolean destroyAtEnd = false;

    /**
     * @see PhotonFxNotifies#rateFor
     */
    @Configurable(name = "es.notify.play_rate", tips = "es.notify.play_rate.tips")
    @ConfigNumber(range = {0, 10})
    private float playRate = 1f;

    /**
     * Unreal's {@code bApplyRateScaleAsTimeDilation}.
     *
     * <p>⚠️ Pushed <b>every tick</b> here rather than only at the spawn Unreal sets it on: a
     * montage's rate is a runtime number a script can change mid-play ({@code Set Play Rate}), and a
     * window that read it once would keep an FX at the speed the window happened to open at.
     *
     * @see PhotonFxNotifies#rateFor
     */
    @Configurable(name = "es.notify.follow_animation_rate", tips = "es.notify.follow_animation_rate.tips")
    private boolean followAnimationRate = false;

    /** Editor only, 0 = a fresh one every time — see {@link PlaysPhotonFx#editorSeed()}. */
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

    public TimedPhotonFxNotify() {
    }

    public TimedPhotonFxNotify(String fx) {
        setFx(fx);
    }

    @Override
    public String fx() {
        return fx;
    }

    public void setFx(String fx) {
        this.fx = fx == null ? "" : fx;
    }

    @Override
    public float playRate() {
        return playRate;
    }

    public void setPlayRate(float playRate) {
        this.playRate = Math.max(0f, playRate);
    }

    @Override
    public boolean followsAnimationRate() {
        return followAnimationRate;
    }

    public void setFollowAnimationRate(boolean follow) {
        this.followAnimationRate = follow;
    }

    @Override
    public String bone() {
        return bone.name();
    }

    @Override
    public void setBone(String bone) {
        this.bone = BoneName.of(bone);
    }

    /**
     * Whether the FX starts out following the bone — {@link PlaysPhotonFx}'s question, asked once
     * when the FX is spawned. The rest of the window is {@link #attachAt}, pushed every tick.
     */
    @Override
    public boolean attached() {
        return attachAt(0f) > 0f;
    }

    /** The plain two answers: follow it (the default, which holds no Photon object at all) or do not. */
    public void setAttached(boolean attached) {
        this.attach = attached ? null : NumberFunction.constant(0f);
    }

    @Nullable
    public NumberFunction attach() {
        return attach;
    }

    /** Null goes back to "follow it for the whole window". */
    public void setAttach(@Nullable NumberFunction attach) {
        this.attach = attach;
    }

    /**
     * ⚠️⚠️ Attached is written and read <b>by hand</b>, not by the persisted walk.
     *
     * <p>Photon's {@code NumberFunction} is persisted through a codec its own plugin registers, and
     * only on a client ({@code PhotonLDLibPlugin}); the type's static initialiser builds that codec
     * from a Minecraft registry. Left to the walk, every headless save of a Timed Photon FX died with
     * "No payload found for NumberFunction" — including the clip codec's own tests. Written this way,
     * a notify that has no curve (the default, and every clip authored before this) never touches the
     * type at all, and one that has can only be read where Photon is loaded, which is where a
     * client-only notify lives anyway.
     */
    @Override
    public CompoundTag save() {
        CompoundTag tag = super.save();
        if (attach != null) {
            NumberFunction.CODEC.encodeStart(NbtOps.INSTANCE, attach).result()
                    .ifPresent(encoded -> tag.put("attach", encoded));
        }
        return tag;
    }

    /**
     * ⚠️ Also reads the boolean {@code Attached} of a clip saved before it became a number. The field
     * was renamed on the way ({@code attached} → {@code attach}), so nothing else would have looked
     * at the old key and every such notify would have come back attached — silently re-attaching
     * effects an author had deliberately let go of.
     */
    @Override
    public void load(@Nullable CompoundTag tag) {
        super.load(tag);
        attach = null;
        if (tag == null) {
            return;
        }
        if (tag.contains("attach")) {
            attach = NumberFunction.CODEC.parse(NbtOps.INSTANCE, tag.get("attach")).result().orElse(null);
        } else if (tag.contains("attached")) {
            setAttached(tag.getBoolean("attached"));
        }
    }

    /** The follow weight at {@code progress} through the window, clamped to {@code [0, 1]}. */
    public float attachAt(float progress) {
        if (attach == null) {
            return 1f;   // nothing authored: follow the bone, as a Timed Photon FX always has
        }
        float at = Math.max(0f, Math.min(1f, progress));
        Number value = attach.get(at, () -> 1f);
        return value == null ? 1f : Math.max(0f, Math.min(1f, value.floatValue()));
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
        return FxPickers.labelOf(fx);
    }

    // ---- inspector

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        FxPickers.addPhotonFxPicker(father, "es.notify.fx", () -> fx, this::setFx);
        ConfiguratorParser.createConfigurators(father, this);
        father.addConfigurator(advancedRows());
    }

    /** Persona's Advanced fold on the Niagara notify: the progress parameter and the curve pairs. */
    private Configurator advancedRows() {
        ConfiguratorGroup group = new ConfiguratorGroup("es.notify.advanced_fx", true);
        SelectorConfigurator<Progress> mode = new SelectorConfigurator<>("es.notify.progress",
                () -> progress, this::setProgress, Progress.NONE, false, List.of(Progress.values()),
                value -> value.name().charAt(0) + value.name().substring(1).toLowerCase(Locale.ROOT));
        mode.setTips(net.minecraft.network.chat.Component.translatable("es.notify.progress.tips"));
        group.addConfigurator(mode);
        FxPickers.addObjectPicker(group, "es.notify.progress_object", () -> fx,
                () -> progressObject, value -> progressObject = value);
        // FLOAT only, both here and on a curve row: what these rows write is a fraction, and an INT
        // slot offered one turns a 0..1 ramp into a step function that reads as an FX that ignores
        // the window (doc 27 §9.5)
        FxPickers.addSlotPicker(group, "es.notify.progress_slot", () -> fx, () -> progressObject,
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
        FxPickers.addObjectPicker(row, "es.notify.curve_object", () -> fx,
                () -> get.get().object(), value -> set.accept(new CurveBinding(get.get().curve(), value, get.get().path())));
        FxPickers.addSlotPicker(row, "es.notify.curve_slot", () -> fx, () -> get.get().object(),
                FxPickers.FLOAT_ONLY,
                () -> get.get().path(), value -> set.accept(new CurveBinding(get.get().curve(), get.get().object(), value)));
        return row;
    }

    // ---- the window

    @Override
    @Nullable
    public Running begin(NotifyContext ctx) {
        PhotonFxInstance instance = PhotonFxNotifies.spawn(ctx, this);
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
        // ⚠️ Every tick, not once at the start: Attached is a curve over the window, so "follow the
        // bone until the blade passes, then let the trail hang in the air" is one field rather than
        // two notifies.
        running.instance.setFollow(attachAt(progressAt(running.elapsed, ctx.event().duration(), Progress.FORWARD)));
        // likewise every tick: a montage's rate is a runtime number (Montage_Play's argument, a
        // script's Set Play Rate), so a window that read it only at its spawn would hold the FX at
        // whatever speed the window happened to open at
        running.instance.setPlayRate(PhotonFxNotifies.rateFor(ctx, this));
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
