package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayback;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PoseBoneLocator;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.FXHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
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
        // ⚠️ The tree's side first, Photon second. This playback is installed process-wide, so a
        // script on the INTEGRATED server reaches it too; a server tree gets the dedicated server's
        // answer — nothing here draws — rather than an FX loaded on the server thread, which
        // compiles shaders off the render thread and breaks every Photon material for the session.
        Level level = FXPlayerComponent.levelOf(tree);
        if (level == null || !level.isClientSide()) {
            return null;
        }
        ResourceLocation id = fx == null || fx.isEmpty() ? null : ResourceLocation.tryParse(fx);
        FX effect = id == null ? null : FXHelper.getFX(id);
        if (effect == null) {
            return null;
        }
        AnchoredEffectExecutor executor = new AnchoredEffectExecutor(effect, level, anchor, attached);
        executor.setOffset(new Vector3f(offset));
        executor.setRotation(new Quaternionf().rotationXYZ(
                (float) Math.toRadians(rotationDegrees.x), (float) Math.toRadians(rotationDegrees.y),
                (float) Math.toRadians(rotationDegrees.z)));
        executor.setScale(new Vector3f(scale));
        FxInstance instance = new FxInstance(executor, new EffectSource.Script(tag == null ? "" : tag));
        executor.start();
        LiveEffects.of(tree).register(instance);
        return instance;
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
    @Nullable
    public FxHandle ofComponent(ESComponent component) {
        ESObject owner = component.owner();
        PrefabInstance tree = owner == null ? null : owner.tree();
        LiveEffects effects = tree == null ? null : LiveEffects.existing(tree);
        return effects == null ? null : effects.ofComponent(component);
    }

    @Override
    public void stopAll(PrefabInstance tree, boolean force) {
        LiveEffects effects = LiveEffects.existing(tree);
        if (effects != null) {
            effects.stopAll(force);
        }
    }
}
