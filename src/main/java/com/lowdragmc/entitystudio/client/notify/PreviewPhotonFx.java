package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import com.lowdragmc.photon.client.FXSceneOptions;
import com.lowdragmc.photon.client.PhotonParticleManager;

/**
 * An editor preview's particle scene — what an effect notify plays into when there is no world.
 *
 * <p>Photon's own FX editor embeds a {@link PhotonParticleManager} in an LDLib2 scene this exact
 * way ({@code gui/editor/view/scene/SceneView.java:64-130}): the manager goes onto the dummy level
 * <b>before</b> {@code Scene.createScene}, which copies it into the renderer; {@code play()} is
 * what lets it tick; an effect emitted with the level as its executor's level lands in it by
 * itself ({@code IFXObject.emit} routes to a {@code DummyWorld}'s manager).
 *
 * <p><b>How an effect finds this level is not this record.</b> Every preview that makes one also
 * binds it to the tree ({@code LivePhotonFx.bindLevel}), and that is the single lookup a notify, a
 * script and an FX Player all go through ({@code FxSpawns.levelOf}) — one answer rather than one
 * per caller. The preview's driver still offers this under
 * {@code NotifyEnvironment.service(PreviewPhotonFx.class)}, and what it is for now is
 * {@link #liveParticles()}: a test counting what is actually in the air.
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
}
