package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.runtime.notify.ConfiguredInstantNotify;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import org.joml.Vector3f;

/**
 * <b>Play Effect</b> — Unreal's {@code UAnimNotify_PlayParticleEffect} / {@code PlayNiagaraEffect}
 * ({@code AnimNotify_PlayParticleEffect.cpp:86-131}), with a Photon FX for the system: spawned once
 * at a bone with an offset, a rotation and a scale, attached to it or left where it was, and then
 * left to live out its own timeline. A looping FX lives until the body does — the author's
 * business, as Unreal's warning about looping systems says ({@code .cpp:100-104}); a window that
 * ends is {@link TimedEffectNotify}.
 *
 * <p>A client class registered by the client alone ({@link ClientNotifyTypes}); see
 * {@link PlaySoundNotify} for why the environment is asked which side is delivering, and
 * {@link EffectNotifies#spawn} for where the effect goes.
 */
public final class PlayEffectNotify extends ConfiguredInstantNotify
        implements com.lowdragmc.entitystudio.core.notify.PlacedNotify {

    public static final String ID = "es:play_effect";
    public static final NotifyType<PlayEffectNotify> TYPE = NotifyTypes.register(
            NotifyType.builder(ID, NotifyKind.INSTANT, PlayEffectNotify::new).color(0xFFC79BFF).build());

    /** The Photon FX id, {@code namespace:path} under {@code assets/<ns>/fx/}; drawn as a search, not a text field. */
    @Persisted
    private String effect = "";

    @Configurable(name = "es.notify.bone", tips = "es.notify.bone.tips")
    private com.lowdragmc.entitystudio.core.skeleton.BoneName bone = com.lowdragmc.entitystudio.core.skeleton.BoneName.EMPTY;

    @Configurable(name = "es.notify.location_offset", tips = "es.notify.location_offset.tips")
    private Vector3f locationOffset = new Vector3f();

    @Configurable(name = "es.notify.rotation_offset", tips = "es.notify.rotation_offset.tips")
    private Vector3f rotationOffset = new Vector3f();

    @Configurable(name = "es.notify.scale")
    private Vector3f scale = new Vector3f(1f, 1f, 1f);

    @Configurable(name = "es.notify.attached", tips = "es.notify.attached.tips")
    private boolean attached = true;

    public PlayEffectNotify() {
    }

    public PlayEffectNotify(String effect) {
        setEffect(effect);
    }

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
        this.bone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of(bone);
    }

    public boolean attached() {
        return attached;
    }

    public void setAttached(boolean attached) {
        this.attached = attached;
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
        return EffectNotifies.labelOf(effect);
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        EffectNotifies.addEffectPicker(father, () -> effect, this::setEffect);
        ConfiguratorParser.createConfigurators(father, this);
    }

    @Override
    public void notify(NotifyContext ctx) {
        EffectNotifies.spawn(ctx, effect, bone.name(), attached, locationOffset, rotationOffset, scale);
    }
}
