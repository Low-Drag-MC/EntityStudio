package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.photon.client.FXSceneOptions;
import com.lowdragmc.photon.client.PhotonParticleManager;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.function.Predicate;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.ParticleRenderType;
import org.jetbrains.annotations.Nullable;

/**
 * A preview's particles, drawn once its meshes are, as the level draws them.
 *
 * <p>A scene draws its particles with its blocks and its scene objects after both, and a prefab's meshes are drawn by
 * a scene object: a particle that writes no depth was painted over by every mesh behind it. So while a prefab is shown
 * ({@link #waitForMeshes}) what the scene asks for is held, and drawn when whoever draws the meshes says they are done
 * ({@link #drawHeld}). Render thread.
 */
public final class PreviewParticles extends PhotonParticleManager {

    private record Held(PoseStack pose, Camera camera, float partialTick, Predicate<ParticleRenderType> types) {}

    private boolean waiting;
    // a scene asks twice a frame, or once when it has no blocks
    @Nullable
    private Held opaque;

    @Nullable
    private Held translucent;

    public PreviewParticles(FXSceneOptions options) {
        super(options);
    }

    /** Whether meshes are drawn after the scene's blocks, and {@link #drawHeld} is called after them. */
    public void waitForMeshes(boolean waiting) {
        this.waiting = waiting;
        opaque = null;
        translucent = null;
    }

    @Override
    public void render(PoseStack pose, Camera camera, float partialTick, Predicate<ParticleRenderType> types) {
        if (!waiting) {
            super.render(pose, camera, partialTick, types);
            return;
        }
        // the scene pops the pose it passed
        PoseStack copy = new PoseStack();
        copy.last().pose().set(pose.last().pose());
        copy.last().normal().set(pose.last().normal());
        Held held = new Held(copy, camera, partialTick, types);
        if (types.test(ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT)) {
            translucent = held;
        } else {
            opaque = held;
        }
    }

    /** Draws what the scene asked for this frame, under the matrices it still has. */
    public void drawHeld() {
        Held first = opaque;
        Held second = translucent;
        opaque = null;
        translucent = null;
        draw(first);
        draw(second);
    }

    private void draw(@Nullable Held held) {
        if (held != null) {
            super.render(held.pose(), held.camera(), held.partialTick(), held.types());
        }
    }
}
