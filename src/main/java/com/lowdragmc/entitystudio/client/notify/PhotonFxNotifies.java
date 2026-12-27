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
 *   <li>a client's world: the host entity's level, so the particles join the world's engine;
 *   <li>an editor preview: the dummy level the preview bound to the tree ({@link LivePhotonFx#bindLevel}), whose
 *       particle manager the scene draws;
 *   <li>the integrated server, in the same JVM: nothing ({@link ClientNotifies}).
 * </ul>
 */
final class PhotonFxNotifies {

    private PhotonFxNotifies() {}

    /**
     * Plays {@code effect} for this delivery, or returns null when there is nowhere to play it: the wrong side, a
     * delivery on nothing that belongs to a tree, a preview that bound no level, an id no {@code .fx} answers to.
     *
     * <p>The instance is registered with the body's {@link LivePhotonFx} under the notify's identity, so a script can
     * find it again by the notify's name and a tree going away ends it.
     *
     * <p>The level is the tree's ({@link FxSpawns#levelOf}) when the delivery has a tree, else the preview's
     * {@link PreviewPhotonFx} service: a clip player previewing without a body object under the notify still has
     * somewhere to draw. Asking only the tree left the clip editor's Timed Effect drawing nothing.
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
            instance.setForcedDeath(notify.forcedDeath());
            // at the spawn, as Unreal's SetCustomTimeDilation is; a window pushes it again per dispatch
            instance.setPlayRate(rateFor(ctx, notify));
            // the pose of this moment: each client copies the body it draws, as the notify fires there
            PoseCopyRows.copyInto(instance, notify, body, () -> null);
        }
        return instance;
    }

    /**
     * The effect a paused preview's replay already shows for {@code notify} ({@link PreviewFxHandoff}), or null. The
     * replay started it at the notify's own rate; this delivery also knows the montage's.
     */
    @Nullable
    static PreviewFxHandoff.Parked adopt(NotifyContext ctx, PlaysPhotonFx notify) {
        PreviewFxHandoff handoff = ctx.env().service(PreviewFxHandoff.class);
        PreviewFxHandoff.Parked parked = handoff == null ? null : handoff.take(notify);
        if (parked != null) {
            parked.instance().setPlayRate(rateFor(ctx, notify));
        }
        return parked;
    }

    /**
     * How fast this playback should run: the notify's own {@code Play Rate}, times the animation's rate when the
     * notify asks for it.
     *
     * <p>Unreal's {@code bApplyRateScaleAsTimeDilation} ({@code UAnimNotifyState_TimedNiagaraEffect::SpawnEffect})
     * takes it from {@code Animation->RateScale}, the asset's authored rate. Ours takes it from the montage instance
     * that fired the notify ({@code MontageInstance.playRate}): what {@code Montage_Play}'s rate argument and a
     * script's {@code Set Play Rate} produce, so a montage played at half speed carries its FX with it, and no
     * asset-level constant had to be invented.
     *
     * <p>A clip or graph source reads 1, a real limit rather than an oversight: a notify crossing on a
     * {@code SequencePlayer} inside a graph is delivered with no rate ({@code NotifyRef} carries weight and time, not
     * rate). The editor transport's speed is not in it either; Persona's playback slider does not scale a Niagara
     * notify's FX in Unreal for the same reason. Both would need every producer to declare a rate on
     * {@code NotifyRef}; see doc 27 §9.14.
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
        // abs: a montage played backwards is still an FX playing forwards at that speed, as Unreal does on its
        // progress path (FMath::Abs(Animation->RateScale))
        return instance == null ? 1f : Math.abs(instance.playRate());
    }
}
