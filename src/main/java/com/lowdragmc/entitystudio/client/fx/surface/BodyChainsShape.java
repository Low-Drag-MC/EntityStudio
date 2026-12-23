package com.lowdragmc.entitystudio.client.fx.surface;

import com.lowdragmc.entitystudio.client.fx.PhotonFxExecutor;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.photon.client.fx.IEffectExecutor;
import com.lowdragmc.photon.client.gameobject.RuntimeValue;
import com.lowdragmc.photon.client.gameobject.emitter.IParticleEmitter;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction3;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import com.lowdragmc.photon.client.gameobject.particle.TileParticle;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A Photon emission shape: chains that hold the body the effect plays on to the ground. An emitter draws one part of
 * them, a particle for each link or each stake, which stay on the body and in the ground by themselves; or gives off its
 * own particles anywhere along them. An effect has one set of chains: of two emitters for the same part, only the first
 * has anything to draw.
 */
@LDLRegisterClient(name = "es_body_chains", registry = "photon:shape")
public class BodyChainsShape extends BodyShape {

    public enum Part {
        LINKS,
        STAKES,
        ALONG
    }

    @Configurable(name = "es.body_chains.part", tips = "es.body_chains.part.tips")
    private Part part = Part.LINKS;

    @Configurable(name = "es.body_chains.spacing", tips = "es.body_chains.spacing.tips")
    @ConfigNumber(
            range = {0.02, 10},
            wheel = 0.01)
    private float spacing = 0.152f;

    @Configurable(name = "es.body_chains.twist", tips = "es.body_chains.twist.tips")
    @ConfigNumber(
            range = {-180, 180},
            wheel = 5)
    private float twist = 90f;

    @Nullable
    private static BodyChains onSomebody;

    private final Vector3f point = new Vector3f();
    private final Vector3f way = new Vector3f();

    public BodyChainsShape() {}

    public BodyChainsShape(Part part) {
        this.part = part;
    }

    @Override
    void tick(ParticleEmitter emitter, IEffectExecutor executor) {
        if (!(executor instanceof PhotonFxExecutor ours)
                || !emitter.runtime().shape.isEnable()) {
            return;
        }
        BodyChains chains = BodyChains.of(ours);
        chains.tick(emitter, executor, part);
        switch (part) {
            case LINKS -> chains.drawLinks(emitter, spacing, twist * Mth.DEG_TO_RAD);
            case STAKES -> chains.drawStakes(emitter);
            case ALONG -> {}
        }
    }

    @Override
    public void nextPosVel(
            TileParticle particle, IParticleEmitter emitter, Vector3f position, Vector3f rotation, Vector3f scale) {
        BodyChains chains =
                emitter.getEffectExecutor() instanceof PhotonFxExecutor ours ? BodyChains.of(ours) : onSomebody();
        if (part == Part.ALONG) {
            if (chains.sample(particle.getRandomSource(), point, way)) {
                put(particle, emitter, chains.surface(), point, way, position);
            } else {
                particle.setRemoved(true);
            }
        } else if (chains == onSomebody) {
            stay(particle, emitter, chains, position);
        } else if (!chains.take(particle)) {
            // the emitter's own Emission is for where nobody is
            particle.setRemoved(true);
        }
    }

    private static BodyChains onSomebody() {
        if (onSomebody == null) {
            onSomebody = BodyChains.onSomebody();
        }
        return onSomebody;
    }

    /** Nothing moves them there: each of those given off together is one, and stays where it is. */
    private void stay(TileParticle particle, IParticleEmitter emitter, BodyChains chains, Vector3f position) {
        int index = particle.getParticleBatchIndex();
        boolean any = part == Part.LINKS
                ? chains.link(index, spacing, twist * Mth.DEG_TO_RAD, point, way)
                : chains.stake(index, point, way);
        if (!any) {
            particle.setRemoved(true);
            return;
        }
        if (emitter instanceof ParticleEmitter particles) {
            particles.runtime().startRotation.set(new Once(particles.runtime().startRotation, way));
        }
        put(particle, emitter, chains.surface(), point, way.zero(), position);
    }

    /** The start rotation of the one particle being placed, which Photon asks for right after its place. */
    private static final class Once extends NumberFunction3 {
        private final RuntimeValue<NumberFunction3> of;

        Once(RuntimeValue<NumberFunction3> of, Vector3f degrees) {
            super(degrees.x, degrees.y, degrees.z);
            this.of = of;
        }

        @Override
        public Vector3f get(RandomSource random, float t) {
            of.clear();
            return super.get(random, t);
        }
    }
}
