package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.BoneAnchor;
import com.lowdragmc.entitystudio.client.fx.FxSpawns;
import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.fx.PhotonFxSource;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEnvironment;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * What {@link PlayPhotonFxNotify} and {@link TimedPhotonFxNotify} share: the spawn — where the effect
 * goes depends on where the notify fired.
 *
 * <ul>
 *   <li><b>a client's world</b>: the host entity's level, so the particles join the world's engine;</li>
 *   <li><b>an editor preview</b>: the dummy level the preview bound to the tree
 *       ({@link LivePhotonFx#bindLevel}), whose particle manager the scene draws;</li>
 *   <li><b>the integrated server</b>, in the same JVM: nothing. The registry is process-wide; the
 *       environment says which side is delivering.</li>
 * </ul>
 */
final class PhotonFxNotifies {

    private PhotonFxNotifies() {}

    /**
     * Plays {@code effect} for this delivery, or returns null when there is nowhere to play it: the
     * wrong side, a delivery on nothing that belongs to a tree, a preview that bound no level, an
     * id no {@code .fx} answers to.
     *
     * <p>The instance is registered with the body's {@link LivePhotonFx} under the notify's
     * identity, so a script can find it again by the notify's name and a tree going away stops it.
     *
     * <p>The level is the tree's ({@link FxSpawns#levelOf}) when the delivery has a tree, and the
     * preview's {@link PreviewPhotonFx} service otherwise — a clip player previewing without a body
     * object under the notify still has somewhere to draw. ⚠️ Both, not the tree alone: the first
     * version of this method asked only the tree, and the clip editor's Timed Effect drew nothing
     * (the uitest {@code es_notify_tracks} caught it — "particles 0" for the whole window).
     */
    @Nullable
    static PhotonFxInstance spawn(NotifyContext ctx, PlaysPhotonFx notify) {
        NotifyEnvironment env = ctx.env();
        if (!ClientNotifies.deliversHere(env)) {
            return null;
        }
        ESObject body = ctx.host() instanceof ESObject object ? object : null;
        PrefabInstance tree = body == null ? null : body.tree();
        Level level = tree == null ? null : FxSpawns.levelOf(tree);
        if (level == null) {
            PreviewPhotonFx preview = env.service(PreviewPhotonFx.class);
            level = preview == null ? null : preview.level();
        }
        if (level == null) {
            return null;
        }
        // the seed is the editor's business only: in a world every playback should draw a little
        // differently, and an author who pinned one wants the same picture twice while scrubbing
        long seed = env.editorPreview() ? notify.editorSeed() : 0L;
        PhotonFxInstance instance = FxSpawns.spawn(
                level,
                notify.fx(),
                new BoneAnchor(ctx.bones(), notify.bone(), tree == null ? null : tree.host(), body),
                notify.attached(),
                notify.locationOffset(),
                notify.rotationOffset(),
                notify.scale(),
                PhotonFxSource.notify(ctx),
                tree,
                seed);
        if (instance != null) {
            // at the spawn, as Unreal's SetCustomTimeDilation is; a window pushes it again per tick
            instance.setPlayRate(rateFor(ctx, notify));
        }
        return instance;
    }

    /**
     * <b>How fast this playback should run</b>: the notify's own {@code Play Rate}, times the
     * animation's rate when the notify asks for it.
     *
     * <p>Unreal spells the second half {@code bApplyRateScaleAsTimeDilation}
     * ({@code AnimNotifyState_TimedNiagaraEffect.cpp:40-43}) and takes it from
     * {@code Animation->RateScale} — the <i>asset's</i> authored rate. Ours takes it from the
     * <b>montage instance</b> that fired the notify ({@code MontageInstance.playRate}), which is the
     * same number one layer later: it is what {@code Montage_Play}'s rate argument and a script's
     * {@code Set Play Rate} actually produce, so a montage played at half speed carries its FX with
     * it and Unreal's asset-level constant does not have to be invented.
     *
     * <p>⚠️ <b>A clip or graph source reads 1</b>, and that is a real limit rather than an oversight:
     * a notify crossing on a {@code SequencePlayer} inside a graph is delivered with no rate in the
     * plumbing ({@code NotifyRef} carries weight and time, not rate), so there is nothing honest to
     * multiply by. The editor transport's speed is not in it either — Persona's playback slider does
     * not scale a Niagara notify's FX in Unreal for the same reason. Both would need a rate declared
     * on {@code NotifyRef} by every producer; see doc 27 §9.14.
     */
    static float rateFor(NotifyContext ctx, PlaysPhotonFx notify) {
        float rate = Math.max(0f, notify.playRate());
        if (!notify.followsAnimationRate()) {
            return rate;
        }
        return rate * animationRate(ctx);
    }

    /** The rate of the montage that fired this notify, or 1 when it did not come from one. */
    private static float animationRate(NotifyContext ctx) {
        MontagePlayer montages = ctx.montages();
        int id = ctx.fire().ref().montageInstanceId();
        if (montages == null || id == 0) {
            return 1f;
        }
        MontageInstance instance = montages.instance(id);
        // ⚠️ abs: a montage played backwards is still an FX playing forwards at that speed, which is
        // what Unreal does too (FMath::Abs(Animation->RateScale) on the progress path)
        return instance == null ? 1f : Math.abs(instance.playRate());
    }
}
