package com.lowdragmc.entitystudio.client.fx.surface;

import com.lowdragmc.entitystudio.client.fx.PhotonFxExecutor;
import com.lowdragmc.photon.client.fx.IEffectExecutor;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import com.lowdragmc.photon.client.gameobject.emitter.IParticleEmitter;
import com.lowdragmc.photon.client.gameobject.emitter.data.shape.IShape;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleConfig;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import com.lowdragmc.photon.client.gameobject.particle.TileParticle;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** A Photon emission shape that is made by the body the effect plays on, whatever that body is. */
abstract class BodyShape implements IShape {

    /** The one {@code object} gives off its particles from; null for any other emitter, and any other object. */
    @Nullable
    static BodyShape of(IFXObject object) {
        return object instanceof ParticleEmitter emitter && emitter.config.shape.getShape() instanceof BodyShape shape
                ? shape
                : null;
    }

    /** Called each tick for an emitter it is the shape of, before that gives off anything. */
    void tick(ParticleEmitter emitter, IEffectExecutor executor) {
        SurfaceAmount.apply(emitter, this, executor);
    }

    /** Whether what the emitter gives off is by the size of the body, and not the same on any. */
    boolean isAmountBySize() {
        return false;
    }

    /** How many times what is right on a body of a player's size is right on {@code surface}, {@code executor}'s. */
    float times(BodySurface surface, IEffectExecutor executor) {
        return 1f;
    }

    /**
     * Puts {@code particle} at {@code point}, measured from the origin of {@code surface}, to start out {@code way}, which
     * is 1 long. Both are written over.
     *
     * @param position the shape's own, by which it is moved
     */
    static void put(
            TileParticle particle,
            IParticleEmitter emitter,
            BodySurface surface,
            Vector3f point,
            Vector3f way,
            Vector3f position) {
        if (surface != BoxSurface.SOMEBODY) {
            Vec3 origin = originOf(surface, particle.getConfig(), emitter);
            point.add((float) (origin.x - emitter.fxOriginX()), (float) (origin.y - emitter.fxOriginY()), (float)
                    (origin.z - emitter.fxOriginZ()));
            intoShape(particle, emitter, point, way);
            // an effect scaled to nothing has no way back into its space
            if (!point.isFinite() || !way.isFinite()) {
                particle.setRemoved(true);
                return;
            }
        }
        particle.setSimPos(point.add(position).add(particle.getSimPosWithoutNoise()), true);
        // the speed Photon's own shapes start at, for Start Speed to mean the same
        particle.setInternalVelocity(way.mul(0.05f));
    }

    /** Where in the level places on {@code surface} are measured from, for the particles of {@code emitter}. */
    static Vec3 originOf(BodySurface surface, ParticleConfig config, IParticleEmitter emitter) {
        // what stays with the effect is put in its space as the last frame left it, a tick's way behind the body
        if (config.getSimulationSpace() == ParticleConfig.Space.Local
                && emitter.getEffectExecutor() instanceof PhotonFxExecutor ours
                && ours.ownerPlace() != null) {
            return ours.ownerPlace();
        }
        return surface.origin();
    }

    /** From the effect's space into the one a shape puts particles in: back through what Photon is to do with them. */
    private static void intoShape(TileParticle particle, IParticleEmitter emitter, Vector3f point, Vector3f way) {
        ParticleConfig.ScalingMode mode = particle.getRuntime().getScalingMode();
        if (particle.getConfig().getSimulationSpace() == ParticleConfig.Space.Local) {
            Matrix4f into = emitter.getFxToSim();
            into.transformPosition(point);
            into.transformDirection(way);
            if (mode == ParticleConfig.ScalingMode.Shape) {
                point.div(emitter.transform().scale());
            }
        } else {
            Matrix4f from = mode == ParticleConfig.ScalingMode.Local && emitter instanceof ParticleEmitter particles
                    ? particles.getEffectiveEmitterToFx()
                    : emitter.fxLocalToWorld();
            Matrix4f into = from.invert(new Matrix4f());
            into.transformPosition(point);
            into.transformDirection(way);
        }
        if (way.lengthSquared() > 0f) {
            way.normalize();
        }
    }
}
