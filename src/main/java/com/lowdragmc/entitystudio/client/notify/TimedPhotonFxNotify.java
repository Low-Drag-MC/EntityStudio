package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.client.fx.FxPropertyTypes;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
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
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.lowdragmc.photon.client.fx.timeline.AnimatedPropertyType;
import com.lowdragmc.photon.client.fx.timeline.property.ColorPropertyType;
import com.lowdragmc.photon.client.gameobject.FXObject;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.Constant;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunctionConfig;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.curve.Curve;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.curve.CurveConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Timed Photon FX — Unreal's {@code UAnimNotifyState_TimedParticleEffect} /
 * {@code UAnimNotifyState_TimedNiagaraEffect}: the FX is spawned when the window opens and stopped when it closes.
 * {@code destroyAtEnd} is Unreal's {@code bDestroyAtEnd}: off lets what is already in the air drain
 * ({@code DeactivateSystem}), on removes it at once ({@code DestroyComponent}). A window cut short — the animation
 * stopped, the preview rewound — closes the same way.
 *
 * <p>What it animates is a list of {@link FxDrive}s, each one property of one object of the FX over the window's own
 * {@code 0..1}. Unreal's {@code TimedNiagaraEffectAdvanced} can only push floats into named Niagara user parameters
 * (the window's progress, and pose curves looked up by name), leaving the VFX artist to decide inside the system what
 * they mean; we reach the properties themselves ({@link FxHandle#drive}). The window does not stretch the FX: the FX
 * runs at its own pace ({@link #playRate}), and the window bounds it and says how far along it is.
 *
 * <p>The {@link Running} state (the {@link PhotonFxInstance} and the seconds elapsed) is the window's, returned from
 * {@link #begin} and handed back to {@link #end}. No window state is kept on the notify, which every body playing the
 * clip shares; the body's {@code LivePhotonFx} also holds the instance, under the notify's name, for anything that
 * asks.
 */
public final class TimedPhotonFxNotify extends ConfiguredStateNotify<TimedPhotonFxNotify.Running>
        implements PlaysPhotonFx {

    public static final String ID = "es:timed_photon_fx";
    public static final NotifyType<TimedPhotonFxNotify> TYPE =
            NotifyTypes.register(NotifyType.builder(ID, NotifyKind.STATE, TimedPhotonFxNotify::new)
                    .color(0xFF9B7BFF)
                    .build());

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
     * How much of the bone's movement the effect takes over the window — a number, not a flag: Constant 1 follows the
     * bone for the whole window (as the default does), Constant 0 fires and forgets, and a Curve says which part of
     * the window is attached.
     *
     * <p>Photon's own {@code NumberFunction} and editor: a sword trail that lets go halfway through a swing is the
     * same kind of authoring as every emitter value in the FX, and the curve widget exists. {@code x} is the window's
     * progress {@code [0, 1]}; {@code y} is the follow weight, and between 0 and 1 the effect sits proportionally
     * between where it let go and where the bone has reached.
     *
     * <p>Null is "follow it, plainly" — the default, deliberately not {@code constant(1)}: {@code NumberFunction}'s
     * static initialiser builds a {@code Codec} from a Minecraft registry, so touching the type outside a running game
     * throws, and a constant default took every headless test that saves a Timed Photon FX down with it.
     */
    @Nullable
    @Configurable(name = "es.notify.attached", tips = "es.notify.attached.tips", persisted = false)
    @NumberFunctionConfig(
            types = {Constant.class, Curve.class},
            min = 0f,
            max = 1f,
            defaultValue = 1.0f,
            curveConfig =
                    @CurveConfig(
                            bound = {0, 1},
                            xAxis = "window",
                            yAxis = "attached"))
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
     * Unreal's {@code bApplyRateScaleAsTimeDilation}. Pushed on every dispatch of the window rather than only at the
     * spawn, where Unreal sets it: a montage's rate can change mid-play ({@code Set Play Rate}), and a window that read
     * it once would keep the FX at the speed it opened at.
     *
     * @see PhotonFxNotifies#rateFor
     */
    @Configurable(name = "es.notify.follow_animation_rate", tips = "es.notify.follow_animation_rate.tips")
    private boolean followAnimationRate = false;

    /** Editor only, 0 = a fresh one every time — see {@link PlaysPhotonFx#editorSeed()}. */
    @Configurable(name = "es.notify.editor_seed", tips = "es.notify.editor_seed.tips")
    private int editorSeed = 0;

    /**
     * What this window animates on its FX, one entry per property (doc 27 §10), sampled at the window's own
     * {@code 0..1} while it is open. Drawn under its own fold and saved by hand, because a drive carries curves or a
     * Photon colour. See {@link FxDrive}.
     */
    private List<FxDrive> drives = List.of();

    public TimedPhotonFxNotify() {}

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
     * Whether the FX starts out following the bone — {@link PlaysPhotonFx}'s question, asked once when the FX is
     * spawned. The rest of the window is {@link #attachAt}, pushed on every dispatch.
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
     * Attached is written and read by hand, not by the persisted walk. Photon's {@code NumberFunction} is persisted
     * through a codec its own plugin registers, only on a client ({@code PhotonLDLibPlugin}), and the type's static
     * initialiser builds that codec from a Minecraft registry: left to the walk, every headless save of a Timed Photon
     * FX died with "No payload found for NumberFunction". This way a notify with no curve (the default) never touches
     * the type, and one with a curve can only be read where Photon is loaded, which is where a client-only notify
     * lives anyway.
     */
    @Override
    public CompoundTag save() {
        CompoundTag tag = super.save();
        if (attach != null) {
            NumberFunction.CODEC
                    .encodeStart(NbtOps.INSTANCE, attach)
                    .result()
                    .ifPresent(encoded -> tag.put("attach", encoded));
        }
        // by hand, like the curves of a clip: a drive carries keyframes, and the annotation-driven
        // accessors have no shape for one
        if (!drives.isEmpty()) {
            tag.put("drives", FxDrive.saveAll(drives));
        }
        return tag;
    }

    /**
     * Also reads the boolean {@code attached} of a clip saved before it became a number: the key was renamed
     * ({@code attached} → {@code attach}), and without this every such notify would come back attached, re-attaching
     * effects an author had deliberately let go of.
     */
    @Override
    public void load(@Nullable CompoundTag tag) {
        super.load(tag);
        attach = null;
        drives = List.of();
        if (tag == null) {
            return;
        }
        if (tag.contains("attach")) {
            attach = NumberFunction.CODEC
                    .parse(NbtOps.INSTANCE, tag.get("attach"))
                    .result()
                    .orElse(null);
        } else if (tag.contains("attached")) {
            setAttached(tag.getBoolean("attached"));
        }
        if (tag.contains("drives")) {
            drives = List.copyOf(FxDrive.loadAll(tag.getList("drives", Tag.TAG_COMPOUND)));
        }
    }

    /** The follow weight at {@code progress} through the window, clamped to {@code [0, 1]}. */
    public float attachAt(float progress) {
        if (attach == null) {
            return 1f; // nothing authored: follow the bone, as a Timed Photon FX always has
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

    // ---- what the window animates

    /** The property animations this window drives, in the order the author added them. */
    public List<FxDrive> drives() {
        return drives;
    }

    public void setDrives(List<FxDrive> drives) {
        this.drives = drives == null ? List.of() : List.copyOf(drives);
    }

    /** Replaces one entry — what an editor row does when a picker or a curve changes. */
    public void setDrive(int index, FxDrive drive) {
        if (index < 0 || index >= drives.size() || drive == null) {
            return;
        }
        List<FxDrive> copy = new ArrayList<>(drives);
        copy.set(index, drive);
        drives = List.copyOf(copy);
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
        father.addConfigurator(driveRows());
    }

    /**
     * What the window animates: the list of targets, and for a colour the colour itself.
     *
     * <p>A numeric row is two pickers (which object, which property); its curves are drawn on the timeline under the
     * notify, beside the animation's other keys and where the window's length is visible — the owner asked for the
     * binding list here and the keys there. A colour row also carries Photon's own colour control
     * ({@link FxColorDrive}): there are no curves to draw for it.
     */
    private Configurator driveRows() {
        // Open, and re-read every tick (LDLib2's forceUpdate), for one reason each.
        //
        // Open, because the + that adds a binding is inside the fold, and nothing else in the pane says a window can
        // animate anything at all.
        //
        // Re-read, because the list changes from outside this pane: every key dragged on the timeline replaces the
        // drive it belongs to, and an undo replaces the lot. A row holding the object it was built with would hand
        // that stale copy back the next time a picker on it changed, throwing away every key drawn since.
        ArrayConfiguratorGroup<FxDrive> rows =
                new ArrayConfiguratorGroup<>("es.notify.drives", false, this::drives, this::driveRow, true);
        rows.setAddDefault(() -> new FxPropertyDrive("", "", null));
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        rows.setCanReorder(true);
        rows.setOnUpdate(list -> setDrives(List.copyOf(list)));
        rows.addButton.setId("es_notify_drive_add");
        rows.removeButton.setId("es_notify_drive_remove");
        return rows;
    }

    private Configurator driveRow(Supplier<FxDrive> get, Consumer<FxDrive> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.setCanCollapse(false);
        fillDriveRow(row, get, set);
        return row;
    }

    /**
     * A row's content: the two pickers, and for a colour the colour itself.
     *
     * <p>Rebuilt by the row itself when what it edits changes ({@link #retarget}). A picker that turns a curve
     * animation into a colour one (or back) changes which controls belong on the row, and the list will not rebuild
     * it: LDLib2's {@code ArrayConfiguratorGroup} only rebuilds an entry whose object stops matching the list's, and
     * the setter that put the new drive in the list put it on the entry too.
     */
    private void fillDriveRow(ConfiguratorGroup row, Supplier<FxDrive> get, Consumer<FxDrive> set) {
        FxPickers.addObjectPicker(
                row,
                "es.notify.drive_object",
                () -> fx,
                () -> get.get().object(),
                value -> retarget(row, get, set, value, get.get().property()));
        FxPickers.addPropertyPicker(
                row,
                "es.notify.drive_property",
                () -> fx,
                () -> get.get().object(),
                () -> get.get().property(),
                value -> retarget(row, get, set, get.get().object(), value));
        // Photon's own control, from Photon's annotation on the drive's field — a colour is the one property whose
        // value is authored here rather than as keys on the timeline
        if (get.get() instanceof FxColorDrive color) {
            ConfiguratorParser.createConfigurators(row, color);
        }
    }

    /**
     * Aims the row's drive somewhere else, and redraws the row onto whatever it now holds.
     *
     * <p>Whenever the drive object changes, not only when its kind does: LDLib2 binds a control to the instance it was
     * built from ({@code ConfiguratorParser} closes over it), and every retarget of a colour row hands back a new
     * {@code FxColorDrive}, so a row left standing keeps Photon's colour control wired to the discarded drive — the
     * author picks {@code gradient}, the notify keeps the old colour, and Inspector and FX disagree from then on.
     * Compared by identity, because {@link #rebound} returns the same object when nothing moved.
     */
    private void retarget(
            ConfiguratorGroup row, Supplier<FxDrive> get, Consumer<FxDrive> set, String object, String property) {
        FxDrive before = get.get();
        FxDrive after = rebound(before, object, property);
        set.accept(after);
        if (before != after) {
            row.removeAllConfigurators();
            fillDriveRow(row, get, set);
        }
    }

    /**
     * A drive aimed somewhere new, holding something that fits where it now points. A colour becomes a colour drive
     * carrying Photon's own function; anything else becomes curves, as many as the property has channels and stepping
     * if it is discrete. Either way it is seeded from the FX's own authored value, so the change is invisible until
     * the author touches it.
     *
     * <p>Same width keeps the curves, and so does a property the FX cannot answer for: an FX that failed to load, or
     * whose author renamed a slot, would otherwise throw away an envelope the moment its row was touched.
     */
    private FxDrive rebound(FxDrive drive, String object, String property) {
        String to = property == null ? "" : property;
        if (drive.object().equals(object) && drive.property().equals(to)) {
            return drive;
        }
        FXObject target = FxPropertyTypes.authored(fx, object);
        AnimatedPropertyType type = target == null ? null : FxPropertyTypes.find(target.getFXObjectType(), to);
        if (type instanceof ColorPropertyType color) {
            return drive instanceof FxColorDrive kept
                    ? kept.retargeted(object, to)
                    : FxColorDrive.seeded(object, to, color.captureHDRColor(target), color.isHDR(target));
        }
        float[] authored = FxPropertyTypes.capture(fx, object, to);
        if (authored == null || (drive instanceof FxPropertyDrive curves && authored.length == curves.channelCount())) {
            return drive.retargeted(object, to);
        }
        return FxPropertyDrive.seeded(
                object,
                to,
                authored,
                FxPropertyTypes.stepped(fx, object, to) ? Interpolation.STEP : Interpolation.LINEAR);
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
        float progress = progressAt(running.elapsed, ctx.event().duration());
        // Every dispatch, not once at the start: Attached is a curve over the window, so "follow the bone until the
        // blade passes, then let the trail hang in the air" is one field rather than two notifies.
        running.instance.setFollow(attachAt(progress));
        // likewise: a montage's rate is a runtime number (Montage_Play's argument, a script's Set Play Rate), so a
        // window that read it only at its spawn would hold the FX at whatever speed it opened at
        running.instance.setPlayRate(PhotonFxNotifies.rateFor(ctx, this));
        pushDrives(running.instance, progress);
    }

    @Override
    public boolean animatesProperties() {
        return !drives.isEmpty();
    }

    /**
     * Drives every property this window animates, sampled at the window's own {@code 0..1}. The handle and the
     * progress are all a drive needs, so a test can watch what is written without a client, and the editor's scrub
     * replay can push the same values for a playhead standing still ({@code PreviewFxScrub}).
     */
    @Override
    public void pushDrives(FxHandle fx, float progress) {
        for (FxDrive drive : drives) {
            if (drive.channelCount() > channelScratch.length) {
                channelScratch = new float[drive.channelCount()];
            }
            drive.push(fx, progress, channelScratch);
        }
    }

    /**
     * Sampling room, reused by every drive of every window: three cells, every keyframed property Photon has, and
     * grown by the loop above for wider ones (a colour takes four, an HDR colour five).
     *
     * <p>On the notify, not on {@link Running}, although a notify is shared by every body playing the clip: it is
     * written and read inside one {@link #pushDrives} call, on the client thread.
     */
    private float[] channelScratch = new float[3];

    /** {@code elapsed / duration} clamped to {@code [0, 1]} — where the window has got to. */
    static float progressAt(float elapsed, float duration) {
        return Math.max(0f, Math.min(1f, elapsed / Math.max(duration, 1e-6f)));
    }
}
