package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayback;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PoseBoneLocator;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The client's {@link FxPlayback}: what a script's FX nodes reach on the side that draws. Spawns
 * through the same {@link PhotonFxExecutor} the notifies and the FX Player use, registers
 * with the tree's {@link LivePhotonFx}, and finds effects back the same way.
 */
public final class ClientFxPlayback implements FxPlayback {

    public static final ClientFxPlayback INSTANCE = new ClientFxPlayback();

    private ClientFxPlayback() {}

    @Override
    @Nullable
    public FxHandle spawnAt(
            ESObject object,
            String fx,
            boolean attached,
            Vector3f offset,
            Vector3f rotationDegrees,
            Vector3f scale,
            String tag) {
        PrefabInstance tree = object.tree();
        if (tree == null) {
            return null;
        }
        return spawn(tree, fx, new ObjectAnchor(object), attached, offset, rotationDegrees, scale, tag);
    }

    @Override
    @Nullable
    public FxHandle spawnAtBone(
            ESObject body,
            String bone,
            String fx,
            boolean attached,
            Vector3f offset,
            Vector3f rotationDegrees,
            Vector3f scale,
            String tag) {
        PrefabInstance tree = body.tree();
        if (tree == null) {
            return null;
        }
        // the pose the body is animated by — the same bone answers a notify on that body
        PoseSourceComponent source = body.getComponentInParent(PoseSourceComponent.class);
        BoneLocator bones = source == null ? BoneLocator.NONE : new PoseBoneLocator(source);
        return spawn(
                tree,
                fx,
                new BoneAnchor(bones, bone, tree.host(), body),
                attached,
                offset,
                rotationDegrees,
                scale,
                tag);
    }

    @Override
    @Nullable
    public FxHandle spawnAbove(
            PrefabInstance tree,
            String fx,
            boolean attached,
            Vector3f offset,
            Vector3f rotationDegrees,
            Vector3f scale,
            String tag) {
        return whileSeen(
                tree, spawn(tree, fx, new AboveBodyAnchor(tree), attached, offset, rotationDegrees, scale, tag));
    }

    @Override
    @Nullable
    public FxHandle spawnAround(
            PrefabInstance tree,
            String fx,
            boolean attached,
            Vector3f offset,
            Vector3f rotationDegrees,
            Vector3f scale,
            String tag) {
        return whileSeen(
                tree, spawn(tree, fx, new AroundBodyAnchor(tree), attached, offset, rotationDegrees, scale, tag));
    }

    @Nullable
    private static PhotonFxInstance whileSeen(PrefabInstance tree, @Nullable PhotonFxInstance made) {
        if (made != null) {
            made.setShownWhile(() -> isSeen(tree.host()));
        }
        return made;
    }

    /** Whether this player would see {@code body}: an invisible one is seen by a spectator, or by its own team. */
    public static boolean isSeen(@Nullable Entity body) {
        LocalPlayer player = Minecraft.getInstance().player;
        return body == null || player == null || !body.isInvisibleTo(player);
    }

    @Nullable
    private static PhotonFxInstance spawn(
            PrefabInstance tree,
            String fx,
            FxAnchor anchor,
            boolean attached,
            Vector3f offset,
            Vector3f rotationDegrees,
            Vector3f scale,
            String tag) {
        // The tree's side first, before anything else is touched. This playback is installed process-wide, so a
        // script on the integrated server reaches it too; a server tree gets the dedicated server's answer (nothing)
        // rather than an FX loaded on the server thread, which compiles shaders off the render thread and breaks every
        // Photon material for the session. Before LivePhotonFx too: making a registry there would be the server
        // thread writing the client's static map.
        Entity host = tree.host();
        if (host != null && !host.level().isClientSide()) {
            return null;
        }
        Level level = FxSpawns.levelOf(tree);
        if (level == null || !level.isClientSide()) {
            return null;
        }
        return FxSpawns.spawn(
                level,
                fx,
                anchor,
                attached,
                offset,
                rotationDegrees,
                scale,
                new PhotonFxSource.Script(tag == null ? "" : tag),
                tree);
    }

    @Override
    @Nullable
    public FxHandle spawnAtLocation(
            PrefabInstance tree,
            String fx,
            Vec3 position,
            Vector3f normal,
            Vector3f offset,
            Vector3f rotationDegrees,
            Vector3f scale,
            String tag) {
        // the FX's up turned out of the surface — Unreal's ImpactNormal.Rotation() turns its forward, which is ours up
        Quaternionf facing = normal.lengthSquared() > 1.0e-8f
                ? new Quaternionf().rotationTo(0f, 1f, 0f, normal.x, normal.y, normal.z)
                : new Quaternionf();
        Matrix4f place = new Matrix4f()
                .translation((float) position.x, (float) position.y, (float) position.z)
                .rotate(facing);
        FxAnchor anchor = new FxAnchor() {
            @Override
            public boolean world(Matrix4f dest, float partialTicks) {
                dest.set(place);
                return true;
            }

            @Override
            public boolean alive() {
                return true;
            }
        };
        return spawn(tree, fx, anchor, false, offset, rotationDegrees, scale, tag);
    }

    @Override
    public List<FxHandle> ofNotify(PrefabInstance tree, String label) {
        LivePhotonFx effects = LivePhotonFx.existing(tree);
        return effects == null ? List.of() : new ArrayList<>(effects.ofNotify(label));
    }

    @Override
    public List<FxHandle> ofTag(PrefabInstance tree, String tag) {
        LivePhotonFx effects = LivePhotonFx.existing(tree);
        return effects == null ? List.of() : new ArrayList<>(effects.ofTag(tag));
    }

    @Override
    public boolean isPlaying(PrefabInstance tree) {
        LivePhotonFx effects = LivePhotonFx.existing(tree);
        return effects != null && effects.size() > 0;
    }

    @Override
    public void stopAll(PrefabInstance tree, boolean force) {
        LivePhotonFx effects = LivePhotonFx.existing(tree);
        if (effects != null) {
            effects.stopAll(force);
        }
    }
}
