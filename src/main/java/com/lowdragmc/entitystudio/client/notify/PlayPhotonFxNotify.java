package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.runtime.notify.ConfiguredInstantNotify;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.util.List;
import java.util.Objects;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Play Effect — Unreal's {@code UAnimNotify_PlayParticleEffect} / {@code PlayNiagaraEffect}
 * ({@code SpawnParticleSystem}), with a Photon FX for the system: spawned once at a bone with an offset, a rotation
 * and a scale, attached to it or left where it was, then left to live out its own timeline. A looping FX lives until
 * the body does — nothing owns it after the spawn, which {@link #loopingHint()} says under the picker; a window that
 * ends is {@link TimedPhotonFxNotify}.
 *
 * <p>A client class registered by the client alone ({@link ClientNotifyTypes}); see {@link ClientNotifies} for why
 * the side is still asked per delivery, and {@link PhotonFxNotifies#spawn} for where the FX goes.
 */
public final class PlayPhotonFxNotify extends ConfiguredInstantNotify implements PlaysPhotonFx {

    public static final String ID = "es:play_photon_fx";
    public static final NotifyType<PlayPhotonFxNotify> TYPE =
            NotifyTypes.register(NotifyType.builder(ID, NotifyKind.INSTANT, PlayPhotonFxNotify::new)
                    .color(0xFFC79BFF)
                    .build());

    /** The Photon FX id, {@code namespace:path} under {@code assets/<ns>/fx/}; drawn as a search, not a text field. */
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

    @Configurable(name = "es.notify.attached", tips = "es.notify.attached.tips")
    private boolean attached = true;

    @Configurable(name = "es.fx.forced_death", tips = "es.fx.forced_death.tips")
    private boolean forcedDeath;

    /** @see PhotonFxNotifies#rateFor */
    @Configurable(name = "es.notify.play_rate", tips = "es.notify.play_rate.tips")
    @ConfigNumber(range = {0, 10})
    private float playRate = 1f;

    /** Unreal's {@code bApplyRateScaleAsTimeDilation}. @see PhotonFxNotifies#rateFor */
    @Configurable(name = "es.notify.follow_animation_rate", tips = "es.notify.follow_animation_rate.tips")
    private boolean followAnimationRate = false;

    /** Editor only, 0 = a fresh one every time — see {@link PlaysPhotonFx#editorSeed()}. */
    @Configurable(name = "es.notify.editor_seed", tips = "es.notify.editor_seed.tips")
    private int editorSeed = 0;

    /** Saved by hand ({@link PoseCopyRows}): the annotation-driven accessors have no list rows that pick from an FX. */
    private List<String> poseCopies = List.of();

    public PlayPhotonFxNotify() {}

    public PlayPhotonFxNotify(String fx) {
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

    @Override
    public boolean attached() {
        return attached;
    }

    public void setAttached(boolean attached) {
        this.attached = attached;
    }

    @Override
    public boolean forcedDeath() {
        return forcedDeath;
    }

    public void setForcedDeath(boolean forcedDeath) {
        this.forcedDeath = forcedDeath;
    }

    @Override
    public int editorSeed() {
        return editorSeed;
    }

    public void setEditorSeed(int editorSeed) {
        this.editorSeed = editorSeed;
    }

    @Override
    public List<String> poseCopies() {
        return poseCopies;
    }

    public void setPoseCopies(@Nullable List<String> emitters) {
        this.poseCopies = emitters == null ? List.of() : List.copyOf(emitters);
    }

    @Override
    public CompoundTag save() {
        CompoundTag tag = super.save();
        PoseCopyRows.save(tag, poseCopies);
        return tag;
    }

    @Override
    public void load(@Nullable CompoundTag tag) {
        super.load(tag);
        poseCopies = PoseCopyRows.load(tag);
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

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    /** {@code GetNotifyName}: the FX's own name. */
    @Override
    public String label() {
        return FxPickers.labelOf(fx);
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        FxPickers.addPhotonFxPicker(father, "es.notify.fx", () -> fx, this::setFx);
        Configurator looping = loopingHint();
        father.addConfigurator(looping);
        // The watcher lives on the group, not on the row it watches. LDLib2 does not tick a child that is not
        // displayed (UIElement.screenTick), so a row hiding itself from its own TICK listener kills the only thing
        // that could bring it back: once the picker pointed at an FX with no looping emitter, the warning was gone
        // for the rest of the session.
        father.addEventListener(UIEvents.TICK, e -> looping.setDisplay(hasLoopingEmitter()));
        ConfiguratorParser.createConfigurators(father, this);
        father.addConfigurator(PoseCopyRows.build(() -> fx, this::poseCopies, this::setPoseCopies));
    }

    /**
     * A red line under the picker while the chosen FX has an emitter that loops on its own: fired from here it never
     * ends, since nothing owns it after the spawn. Unreal refuses a looping system outright (logs and spawns nothing in
     * {@code SpawnParticleSystem}); Photon's emitters loop by default, so refusing would turn away most of an author's
     * library — the line says what will happen and points at the window notify instead. Hidden otherwise.
     */
    private Configurator loopingHint() {
        var hint = new Label();
        hint.setValue(Component.translatable("es.notify.fx.looping.hint"));
        hint.textStyle(style -> style.textColor(ColorPattern.RED.color)
                .textWrap(TextWrap.WRAP)
                .adaptiveWidth(false)
                .adaptiveHeight(true));
        hint.layout(l -> l.flex(1));
        var row = new Configurator("es.notify.fx.looping").addInlineChild(hint);
        row.setId("es_notify_fx_looping");
        row.setDisplay(hasLoopingEmitter());
        // The picker changes the FX without rebuilding the pane, so the row has to follow it; the listener that does
        // that is on the group (buildConfigurator), for the reason given there.
        return row;
    }

    /** Memoised per FX id: the FX is parsed once, not once a tick. */
    public boolean hasLoopingEmitter() {
        if (!Objects.equals(fx, loopingCheckedFor)) {
            loopingCheckedFor = fx;
            looping = FxPickers.hasLoopingEmitter(fx);
        }
        return looping;
    }

    /**
     * Which FX id {@link #looping} was worked out for. Null until the first question; {@link #fx} is never null, so
     * the first question always looks.
     */
    @Nullable
    private transient String loopingCheckedFor;

    private transient boolean looping;

    @Override
    public void notify(NotifyContext ctx) {
        // played from the playhead it sits on: a paused preview's replay already shows it
        if (PhotonFxNotifies.adopt(ctx, this) == null) {
            PhotonFxNotifies.spawn(ctx, this);
        }
    }
}
