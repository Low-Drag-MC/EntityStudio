package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.runtime.notify.ConfiguredInstantNotify;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.Objects;

/**
 * <b>Play Effect</b> — Unreal's {@code UAnimNotify_PlayParticleEffect} / {@code PlayNiagaraEffect}
 * ({@code AnimNotify_PlayParticleEffect.cpp:86-131}), with a Photon FX for the system: spawned once
 * at a bone with an offset, a rotation and a scale, attached to it or left where it was, and then
 * left to live out its own timeline. A looping FX lives until the body does — nothing owns it after
 * the spawn, which is what {@link #loopingHint()} says under the picker; a window that ends is
 * {@link TimedEffectNotify}.
 *
 * <p>A client class registered by the client alone ({@link ClientNotifyTypes}); see
 * {@link PlaySoundNotify} for why the environment is asked which side is delivering, and
 * {@link EffectNotifies#spawn} for where the effect goes.
 */
public final class PlayEffectNotify extends ConfiguredInstantNotify
        implements PlaysEffect {

    public static final String ID = "es:play_effect";
    public static final NotifyType<PlayEffectNotify> TYPE = NotifyTypes.register(
            NotifyType.builder(ID, NotifyKind.INSTANT, PlayEffectNotify::new).color(0xFFC79BFF).build());

    /** The Photon FX id, {@code namespace:path} under {@code assets/<ns>/fx/}; drawn as a search, not a text field. */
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

    /** Editor only, 0 = a fresh one every time — see {@link PlaysEffect#editorSeed()}. */
    @Configurable(name = "es.notify.editor_seed", tips = "es.notify.editor_seed.tips")
    private int editorSeed = 0;

    public PlayEffectNotify() {
    }

    public PlayEffectNotify(String effect) {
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

    /** {@code GetNotifyName}: the effect's own name. */
    @Override
    public String label() {
        return FxPickers.labelOf(effect);
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        FxPickers.addEffectPicker(father, "es.notify.effect", () -> effect, this::setEffect);
        father.addConfigurator(loopingHint());
        ConfiguratorParser.createConfigurators(father, this);
    }

    /**
     * A red line under the picker while the chosen FX has an emitter that loops on its own: fired
     * from here it never ends, since nothing owns it after the spawn. Unreal refuses a looping
     * system outright ({@code AnimNotify_PlayParticleEffect.cpp:100-104}); Photon's emitters loop
     * <b>by default</b>, so refusing would turn away most of an author's library — the line says
     * what will happen and points at the window notify instead. Hidden otherwise.
     */
    private Configurator loopingHint() {
        var hint = new Label();
        hint.setValue(Component.translatable("es.notify.effect.looping.hint"));
        hint.textStyle(style -> style.textColor(ColorPattern.RED.color)
                .textWrap(TextWrap.WRAP)
                .adaptiveWidth(false).adaptiveHeight(true));
        hint.layout(l -> l.flex(1));
        var row = new Configurator("es.notify.effect.looping").addInlineChild(hint);
        row.setId("es_notify_effect_looping");
        row.setDisplay(hasLoopingEmitter());
        // the picker changes the effect without rebuilding the pane, so the row follows it
        row.addEventListener(UIEvents.TICK, e -> row.setDisplay(hasLoopingEmitter()));
        return row;
    }

    /** Memoised per effect id: the FX is parsed once, not once a tick. */
    public boolean hasLoopingEmitter() {
        if (!Objects.equals(effect, loopingCheckedFor)) {
            loopingCheckedFor = effect;
            looping = FxPickers.hasLoopingEmitter(effect);
        }
        return looping;
    }

    /**
     * Which effect id {@link #looping} was worked out for. Null until the first question, and
     * {@link #effect} is never null — so the first question always looks, and no sentinel string
     * has to be invented for "not asked yet".
     */
    @Nullable
    private transient String loopingCheckedFor;
    private transient boolean looping;

    @Override
    public void notify(NotifyContext ctx) {
        EffectNotifies.spawn(ctx, this);
    }
}
