package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;

/**
 * Montage Notify Window — Unreal's {@code UAnimNotify_PlayMontageNotifyWindow}: {@link MontageNotify} with an end.
 * Begin broadcasts {@code OnPlayMontageNotifyBegin}, end {@code OnPlayMontageNotifyEnd}; an {@link AttackNotify} is
 * heard as one of these too. Montage only, always a branching point, for the same reasons.
 */
public final class MontageNotifyWindow extends ConfiguredStateNotify<Void> implements RelabelableByName {

    public static final String ID = "es:montage_notify_window";
    public static final NotifyType<MontageNotifyWindow> TYPE =
            NotifyTypes.register(NotifyType.builder(ID, NotifyKind.STATE, MontageNotifyWindow::new)
                    .montageOnly()
                    .nativeBranchingPoint()
                    .build());

    // a name from the start, as Montage Notify's
    @Configurable(name = "es.notify.name", tips = "es.notify.montage_name.tips")
    private String name = "Notify";

    public MontageNotifyWindow() {}

    public MontageNotifyWindow(String name) {
        this.name = name == null ? "" : name;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public void setName(String name) {
        this.name = name == null ? "" : name;
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    @Override
    public String label() {
        return name;
    }

    @Override
    public boolean canRelabel() {
        return true;
    }

    @Override
    public boolean relabel(String label) {
        return relabelName(label);
    }

    @Override
    @Nullable
    public Void begin(NotifyContext ctx) {
        MontageNotify.broadcast(ctx, name, true);
        return null;
    }

    @Override
    public void end(NotifyContext ctx, @Nullable Void state) {
        MontageNotify.broadcast(ctx, name, false);
    }
}
