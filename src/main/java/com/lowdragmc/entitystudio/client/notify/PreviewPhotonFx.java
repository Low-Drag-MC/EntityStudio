package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import com.lowdragmc.photon.client.FXSceneOptions;
import com.lowdragmc.photon.client.PhotonParticleManager;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import java.util.Queue;
import net.minecraft.client.particle.Particle;

/**
 * An editor preview's particle scene — what an effect notify plays into when there is no world.
 *
 * <p>Set up the way Photon's own FX editor embeds a {@link PhotonParticleManager} in an LDLib2 scene
 * ({@code SceneView}): the manager goes onto the dummy level before {@code Scene.createScene}, which copies it into
 * the renderer; {@code play()} lets it tick; an effect emitted with the level as its executor's level lands in it by
 * itself ({@code IFXObject.emit} routes to a {@code DummyWorld}'s manager).
 *
 * <p>How an effect finds this level is not this record: every preview that makes one also binds it to the tree
 * ({@code LivePhotonFx.bindLevel}), the single lookup a notify, a script and an FX Player all go through
 * ({@code FxSpawns.levelOf}). The preview's driver still offers this under
 * {@code NotifyEnvironment.service(PreviewPhotonFx.class)}, as the fallback for a delivery with no tree
 * ({@code PhotonFxNotifies.spawn}) and for {@link #liveParticles()}: a test counting what is in the air.
 *
 * @param level     the preview's world, the one its scene was created with
 * @param particles the manager the level ticks and the scene draws
 */
public record PreviewPhotonFx(TrackedDummyWorld level, PhotonParticleManager particles) {

    /** Gives {@code level} a Photon particle manager and starts it; call before {@code createScene(level)}. */
    public static PreviewPhotonFx attach(TrackedDummyWorld level) {
        PhotonParticleManager particles = new PhotonParticleManager(FXSceneOptions.DEFAULT);
        level.setParticleManager(particles);
        particles.play();
        return new PreviewPhotonFx(level, particles);
    }

    /** How many particles are alive in the preview right now — what a test asks. */
    public int liveParticles() {
        return particles.getParticleAmount();
    }

    /**
     * Drops everything in the scene, each effect's objects removed for good first: the engine's own clear only forgets
     * them, and what an object holds on the GPU (an emitter's render pass of its own) then waits for the garbage
     * collector. An effect not ticked yet is not in the engine's lists; its owner stops it ({@code LivePhotonFx}).
     */
    public void clear() {
        for (Queue<Particle> queue : particles.particlesByRenderType().values()) {
            for (Particle particle : queue) {
                if (particle instanceof IFXObject object) {
                    object.remove(true);
                }
            }
        }
        particles.clear();
    }
}
