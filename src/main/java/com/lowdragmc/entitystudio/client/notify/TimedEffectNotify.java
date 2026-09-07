package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.FxInstance;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.runtime.notify.ConfiguredStateNotify;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>Timed Effect</b> — Unreal's {@code UAnimNotifyState_TimedParticleEffect} /
 * {@code TimedNiagaraEffect} ({@code AnimNotifyState_TimedParticleEffect.cpp:18-65}): the effect
 * is spawned when the window opens and stopped when it closes. {@code destroyAtEnd} is Unreal's
 * {@code bDestroyAtEnd}: off lets what is already in the air drain ({@code DeactivateSystem}), on
 * removes it at once ({@code DestroyComponent}). A window cut short — the animation stopped, the
 * preview rewound — closes the same way.
 *
 * <p>The {@link FxInstance} is the window's state: returned from {@link #begin}, handed back to
 * {@link #end}. Nothing is kept on the notify, which every body playing the clip shares; the
 * body's {@code LiveEffects} holds it too, under the notify's name, for anything that asks.
 *
 * <p>Unreal's <i>Advanced</i> variant, which pushes the window's progress into the system's user
 * parameters, is the next round (doc 27 §6-4): {@link FxInstance#set} is the slot it would write.
 */
public final class TimedEffectNotify extends ConfiguredStateNotify<FxInstance>
        implements com.lowdragmc.entitystudio.core.notify.PlacedNotify {

    public static final String ID = "es:timed_effect";
    public static final NotifyType<TimedEffectNotify> TYPE = NotifyTypes.register(
            NotifyType.builder(ID, NotifyKind.STATE, TimedEffectNotify::new).color(0xFF9B7BFF).build());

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

    @Configurable(name = "es.notify.destroy_at_end", tips = "es.notify.destroy_at_end.tips")
    private boolean destroyAtEnd = false;

    public TimedEffectNotify() {
    }

    public TimedEffectNotify(String effect) {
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

    public boolean destroyAtEnd() {
        return destroyAtEnd;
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

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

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
    @Nullable
    public FxInstance begin(NotifyContext ctx) {
        return EffectNotifies.spawn(ctx, effect, bone.name(), attached, locationOffset, rotationOffset, scale);
    }

    @Override
    public void tick(NotifyContext ctx, @Nullable FxInstance running) {
    }

    @Override
    public void end(NotifyContext ctx, @Nullable FxInstance running) {
        if (running != null) {
            running.stop(destroyAtEnd);
        }
    }
}
