package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.BoneAnchor;
import com.lowdragmc.entitystudio.client.fx.PhotonFxSource;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.fx.FxSpawns;
import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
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

    private PhotonFxNotifies() {
    }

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
        return FxSpawns.spawn(level, notify.fx(),
                new BoneAnchor(ctx.bones(), notify.bone(), tree == null ? null : tree.host(), body),
                notify.attached(), notify.locationOffset(), notify.rotationOffset(), notify.scale(),
                PhotonFxSource.notify(ctx), tree, seed);
    }
}
