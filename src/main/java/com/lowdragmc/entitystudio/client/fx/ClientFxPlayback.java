package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayback;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PoseBoneLocator;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * The client's {@link FxPlayback}: what a script's FX nodes reach on the side that draws. Spawns
 * through the same {@link AnchoredEffectExecutor} the notifies and the FX Player use, registers
 * with the tree's {@link LiveEffects}, and finds effects back the same way.
 */
public final class ClientFxPlayback implements FxPlayback {

    public static final ClientFxPlayback INSTANCE = new ClientFxPlayback();

    private ClientFxPlayback() {
    }

    @Override
    @Nullable
    public FxHandle spawnAt(ESObject object, String fx, boolean attached, Vector3f offset,
                            Vector3f rotationDegrees, Vector3f scale, String tag) {
        PrefabInstance tree = object.tree();
        if (tree == null) {
            return null;
        }
        return spawn(tree, fx, new ObjectAnchor(object), attached, offset, rotationDegrees, scale, tag);
    }

    @Override
    @Nullable
    public FxHandle spawnAtBone(ESObject body, String bone, String fx, boolean attached, Vector3f offset,
                                Vector3f rotationDegrees, Vector3f scale, String tag) {
        PrefabInstance tree = body.tree();
        if (tree == null) {
            return null;
        }
        // the pose the body is animated by — the same bone answers a notify on that body
        PoseSourceComponent source = body.getComponentInParent(PoseSourceComponent.class);
        BoneLocator bones = source == null ? BoneLocator.NONE : new PoseBoneLocator(source);
        return spawn(tree, fx, new BoneAnchor(bones, bone, tree.host(), body), attached, offset, rotationDegrees,
                scale, tag);
    }

    @Nullable
    private static FxHandle spawn(PrefabInstance tree, String fx, EffectAnchor anchor, boolean attached,
                                  Vector3f offset, Vector3f rotationDegrees, Vector3f scale, String tag) {
        // ⚠️ The tree's side FIRST, before anything else here is touched. This playback is installed
        // process-wide, so a script on the INTEGRATED server reaches it too; a server tree gets the
        // dedicated server's answer — nothing here draws — rather than an FX loaded on the server
        // thread, which compiles shaders off the render thread and breaks every Photon material for
        // the session. Before LiveEffects too: asking that map to make a registry would be the
        // server thread writing the client's static state, which is the same bug one door along.
        Entity host = tree.host();
        if (host != null && !host.level().isClientSide()) {
            return null;
        }
        Level level = FxSpawns.levelOf(tree);
        if (level == null || !level.isClientSide()) {
            return null;
        }
        return FxSpawns.spawn(level, fx, anchor, attached, offset, rotationDegrees, scale,
                new EffectSource.Script(tag == null ? "" : tag), tree);
    }

    @Override
    public List<FxHandle> ofNotify(PrefabInstance tree, String label) {
        LiveEffects effects = LiveEffects.existing(tree);
        return effects == null ? List.of() : new ArrayList<>(effects.ofNotify(label));
    }

    @Override
    public List<FxHandle> ofTag(PrefabInstance tree, String tag) {
        LiveEffects effects = LiveEffects.existing(tree);
        return effects == null ? List.of() : new ArrayList<>(effects.ofTag(tag));
    }

    @Override
    public void stopAll(PrefabInstance tree, boolean force) {
        LiveEffects effects = LiveEffects.existing(tree);
        if (effects != null) {
            effects.stopAll(force);
        }
    }
}
