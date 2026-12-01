package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Montage Notify — Unreal's {@code UAnimNotify_PlayMontageNotify}: the notify that goes back to whoever called Play
 * Montage. It broadcasts {@code OnPlayMontageNotifyBegin} with its name; the {@code Play Montage} node that started
 * this play hears it on its {@code onNotifyBegin} pin (matched by montage instance id, like
 * {@code UPlayMontageCallbackProxy::IsNotifyValid}), and every {@code On Montage Notify Begin} entry on the prefab's
 * scripts hears it by name.
 *
 * <p>Montage only, as Unreal's {@code CanBePlaced} has it: a clip has no Play Montage call to return to. And always a
 * branching point ({@code bIsNativeBranchingPoint}, set in its constructor), so it fires at its instant rather than at
 * the frame's join — a combo window that opened a frame late would eat the input that was meant for it.
 */
public final class MontageNotify extends ConfiguredInstantNotify implements RelabelableByName {

    public static final String ID = "es:montage_notify";
    public static final NotifyType<MontageNotify> TYPE =
            NotifyTypes.register(NotifyType.builder(ID, NotifyKind.INSTANT, MontageNotify::new)
                    .montageOnly()
                    .nativeBranchingPoint()
                    .build());

    // a name from the start: an empty one reaches On Notify Begin as nothing a graph can tell apart or match on
    @Configurable(name = "es.notify.name", tips = "es.notify.montage_name.tips")
    private String name = "Notify";

    public MontageNotify() {}

    public MontageNotify(String name) {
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
    public void notify(NotifyContext ctx) {
        broadcast(ctx, name, true);
    }

    /**
     * Shared with the window and with {@link AttackNotify}, whose window is a montage notify window that hits (see its
     * {@code begin}). Off a montage play there is nothing to reach, as with Unreal's.
     */
    static void broadcast(NotifyContext ctx, String name, boolean begin) {
        MontagePlayer player = ctx.montages();
        if (player != null && ctx.montageInstanceId() > 0) {
            player.broadcastMontageNotify(ctx.fire(), name, begin);
        }
    }
}
