package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyHandler;
import com.lowdragmc.entitystudio.core.notify.NotifyHandlerType;
import com.lowdragmc.entitystudio.core.notify.NotifyHandlers;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import org.jetbrains.annotations.Nullable;

/**
 * The notify kind a gameplay script listens to on a montage — Unreal's
 * {@code UAnimNotify_PlayMontageNotify} and {@code UAnimNotify_PlayMontageNotifyWindow}
 * ({@code AnimNotify_PlayMontageNotify.cpp}): a native branching point that, rather than running
 * anything itself, broadcasts {@code OnPlayMontageNotifyBegin/End} with the notify's name, so the
 * {@code On Montage Notify Begin / End} entries of the scripts on the same prefab fire
 * (doc 24 §4.9.3). An attack's {@code DamageWindow} is one of these.
 *
 * <p>Nothing to configure: the notify's own name is the message. As a point it fires begin only;
 * as a window it fires begin at its start and end at its end. Off a montage — on a plain clip, or
 * in the clip editor's preview — there is no player to reach and it does nothing, which is what
 * Unreal's does too ({@code BranchingPointNotify} is only ever called for a montage).
 */
public final class MontageNotifyWindowHandler extends ConfiguredNotifyHandler {

    public static final String ID = "es:montage_notify_window";
    public static final NotifyHandlerType<MontageNotifyWindowHandler> TYPE =
            NotifyHandlers.ship(ID, MontageNotifyWindowHandler::new);

    @Override
    public NotifyHandlerType<?> type() {
        return TYPE;
    }

    /** Always a branching point on a montage: the window must open at its instant, not at the join. */
    @Override
    public boolean isNativeBranchingPoint() {
        return true;
    }

    @Override
    public void notify(NotifyContext ctx) {
        broadcast(ctx, true);
    }

    @Override
    public void begin(NotifyContext ctx) {
        broadcast(ctx, true);
    }

    @Override
    public void tick(NotifyContext ctx) {
    }

    @Override
    public void end(NotifyContext ctx) {
        broadcast(ctx, false);
    }

    private static void broadcast(NotifyContext ctx, boolean begin) {
        MontagePlayer player = playerOf(ctx);
        if (player != null && ctx.montageInstanceId() > 0) {
            player.fireNotifyWindow(ctx.fire(), begin);
        }
    }

    /** The player of the animated object's blueprint component — the one whose montage fired this. */
    @Nullable
    private static MontagePlayer playerOf(NotifyContext ctx) {
        if (!(ctx.host() instanceof ESObject owner)) {
            return null;
        }
        AnimationBlueprintComponent component = owner.getComponent(AnimationBlueprintComponent.class);
        return component == null ? null : component.montages();
    }

    @Override
    public NotifyHandler copy() {
        return new MontageNotifyWindowHandler();
    }
}
