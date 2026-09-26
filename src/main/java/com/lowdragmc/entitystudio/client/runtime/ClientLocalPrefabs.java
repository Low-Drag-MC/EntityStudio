package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.client.prefab.PrefabRenderContext;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderWalk;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.target.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The client half of {@link LocalPrefabs}</b>: prefabs standing in the world with no entity under them,
 * made, ticked, framed, drawn in the level pass and taken down here. See {@link LocalPrefabs} for why they
 * are not entities.
 *
 * <p>Each is drawn the way a mounted tree is — its place and turn, then the models' half turn
 * ({@link PrefabInstance#MODEL_HALF_TURN}) — so a prefab looks the same standing here as worn by a body.
 */
public final class ClientLocalPrefabs {

    private static final List<Live> LIVE = new ArrayList<>();

    private ClientLocalPrefabs() {
    }

    public static void install() {
        LocalPrefabs.install(ClientLocalPrefabs::spawn);
    }

    @Nullable
    private static LocalPrefabs.LocalPrefab spawn(Level level, ResourceLocation prefab, Vec3 position,
                                                  Quaternionf rotation) {
        PrefabInstance instance = PrefabInstance.in(ESAssets.installed(true)).instantiate(prefab);
        if (instance == null) {
            WarnOnce.warn("local-prefab-missing:" + prefab,
                    "No prefab '{}' on this client, so nothing stands where it would", prefab);
            return null;
        }
        Live live = new Live(level, instance, position, rotation);
        LIVE.add(live);
        return live;
    }

    /** How many stand in the world now — the leak reading. */
    public static int live() {
        return LIVE.size();
    }

    /** A client tick: each tree's tick. */
    public static void tick() {
        for (Live live : List.copyOf(LIVE)) {
            if (!live.destroyed) {
                live.instance.updateTick();
            }
        }
    }

    /** A frame: each tree's frame pass — its worker halves inline, as an editor's document runs them — and its end. */
    public static void frame(float deltaSeconds) {
        for (Live live : List.copyOf(LIVE)) {
            if (!live.destroyed) {
                live.instance.updateFrame(deltaSeconds, true);
                live.instance.afterFrame(deltaSeconds);
            }
        }
    }

    /**
     * The level pass: each tree of this level drawn where it stands. Before the entity pass's queue is flushed,
     * so what it draws is batched and deformed with the rest of the frame.
     */
    public static void render(PoseStack poseStack, MultiBufferSource bufferSource, Vec3 camera) {
        Level level = Minecraft.getInstance().level;
        for (Live live : LIVE) {
            if (live.destroyed || live.level != level) {
                continue;
            }
            poseStack.pushPose();
            poseStack.translate(live.position.x - camera.x, live.position.y - camera.y, live.position.z - camera.z);
            poseStack.mulPose(live.rotation);
            poseStack.mulPose(Axis.YP.rotationDegrees(PrefabInstance.MODEL_HALF_TURN));
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(live.position));
            PrefabRenderWalk.render(live.instance.root(), new PrefabRenderContext(poseStack, bufferSource, light, true));
            poseStack.popPose();
        }
    }

    /** The client left its world: every tree goes. */
    public static void clear() {
        List.copyOf(LIVE).forEach(Live::destroy);
        LIVE.clear();
    }

    private static final class Live implements LocalPrefabs.LocalPrefab {
        private final Level level;
        private final PrefabInstance instance;
        private Vec3 position;
        private final Quaternionf rotation;
        private boolean destroyed;

        private Live(Level level, PrefabInstance instance, Vec3 position, Quaternionf rotation) {
            this.level = level;
            this.instance = instance;
            this.position = position;
            this.rotation = new Quaternionf(rotation);
        }

        @Override
        public PrefabInstance instance() {
            return instance;
        }

        @Override
        public Vec3 position() {
            return position;
        }

        @Override
        public Quaternionf rotation() {
            return new Quaternionf(rotation);
        }

        @Override
        public void setTransform(Vec3 position, Quaternionf rotation) {
            this.position = position;
            this.rotation.set(rotation);
        }

        @Override
        public void destroy() {
            if (destroyed) {
                return;
            }
            destroyed = true;
            LIVE.remove(this);
            instance.destroy();
        }

        @Override
        public boolean isDestroyed() {
            return destroyed;
        }
    }
}
