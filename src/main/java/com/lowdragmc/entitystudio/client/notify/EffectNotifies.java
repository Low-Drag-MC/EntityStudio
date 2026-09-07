package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.BoneAnchor;
import com.lowdragmc.entitystudio.client.fx.EffectSource;
import com.lowdragmc.entitystudio.client.fx.FxInstance;
import com.lowdragmc.entitystudio.client.fx.FxSpawns;
import com.lowdragmc.entitystudio.client.fx.LiveEffects;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEnvironment;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * What {@link PlayEffectNotify} and {@link TimedEffectNotify} share: the spawn — where the effect
 * goes depends on where the notify fired.
 *
 * <ul>
 *   <li><b>a client's world</b>: the host entity's level, so the particles join the world's engine;</li>
 *   <li><b>an editor preview</b>: the dummy level the preview bound to the tree
 *       ({@link LiveEffects#bindLevel}), whose particle manager the scene draws;</li>
 *   <li><b>the integrated server</b>, in the same JVM: nothing. The registry is process-wide; the
 *       environment says which side is delivering.</li>
 * </ul>
 */
final class EffectNotifies {

    private EffectNotifies() {
    }

    /**
     * Plays {@code effect} for this delivery, or returns null when there is nowhere to play it: the
     * wrong side, a delivery on nothing that belongs to a tree, a preview that bound no level, an
     * id no {@code .fx} answers to.
     *
     * <p>The instance is registered with the body's {@link LiveEffects} under the notify's
     * identity, so a script can find it again by the notify's name and a tree going away stops it.
     *
     * <p>The level is the tree's ({@link FxSpawns#levelOf}) when the delivery has a tree, and the
     * preview's {@link PreviewEffects} service otherwise — a clip player previewing without a body
     * object under the notify still has somewhere to draw. ⚠️ Both, not the tree alone: the first
     * version of this method asked only the tree, and the clip editor's Timed Effect drew nothing
     * (the uitest {@code es_notify_tracks} caught it — "particles 0" for the whole window).
     */
    @Nullable
    static FxInstance spawn(NotifyContext ctx, String effect, String bone, boolean attached,
                            Vector3f offset, Vector3f rotationDegrees, Vector3f scale) {
        NotifyEnvironment env = ctx.env();
        if (!ClientNotifies.deliversHere(env)) {
            return null;
        }
        ESObject body = ctx.host() instanceof ESObject object ? object : null;
        PrefabInstance tree = body == null ? null : body.tree();
        Level level = tree == null ? null : FxSpawns.levelOf(tree);
        if (level == null) {
            PreviewEffects preview = env.service(PreviewEffects.class);
            level = preview == null ? null : preview.level();
        }
        if (level == null) {
            return null;
        }
        return FxSpawns.spawn(level, effect, new BoneAnchor(ctx.bones(), bone, tree == null ? null : tree.host(), body),
                attached, offset, rotationDegrees, scale, EffectSource.notify(ctx), tree);
    }
}
