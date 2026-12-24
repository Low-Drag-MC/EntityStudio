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
import org.joml.Vector3fc;

/** A Photon emission shape that is made by the body the effect plays on, whatever that body is. */
abstract class BodyShape implements IShape {

    /** Blocks a tick, what Photon's own shapes start particles at, for Start Speed to mean the same. */
    private static final float SPEED = 0.05f;
    /** How much of its speed one that stays where it is put keeps: it goes nowhere, and still has a way it points. */
    static final float STILL = 0.001f;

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
        if (!intoShape(particle, emitter, surface, point, way)) {
            particle.setRemoved(true);
            return;
        }
        particle.setSimPos(point.add(position).add(particle.getSimPosWithoutNoise()), true);
        particle.setInternalVelocity(way.mul(SPEED));
    }

    /**
     * Has {@code particle}, put somewhere by {@link #put} before, go to {@code point} in this tick, which is measured as it
     * is there, and stay but for pointing {@code way}. Both are written over.
     */
    static void move(
            TileParticle particle,
            ParticleEmitter emitter,
            BodySurface surface,
            Vector3f point,
            Vector3f way,
            Vector3f position) {
        if (!intoShape(particle, emitter, surface, point, way)) {
            return;
        }
        point.add(position);
        // what Photon does itself with where a shape puts one
        ParticleConfig.ScalingMode mode = particle.getRuntime().getScalingMode();
        if (particle.getConfig().getSimulationSpace() != ParticleConfig.Space.Local) {
            Matrix4f from = mode == ParticleConfig.ScalingMode.Local
                    ? emitter.getEffectiveEmitterToFx()
                    : emitter.fxLocalToWorld();
            Matrix4f to = emitter.getFxToSim();
            to.transformPosition(from.transformPosition(point));
            to.transformDirection(from.transformDirection(way));
        } else if (mode == ParticleConfig.ScalingMode.Shape) {
            point.mul(emitter.transform().scale());
        }
        particle.setRawSimPos(point, false);
        particle.setInternalVelocity(way.mul(SPEED * STILL));
    }

    /** False for an effect scaled to nothing, which has no way back into its space. */
    private static boolean intoShape(
            TileParticle particle, IParticleEmitter emitter, BodySurface surface, Vector3f point, Vector3f way) {
        if (surface != BoxSurface.SOMEBODY) {
            Vec3 origin = originOf(surface, particle.getConfig(), emitter);
            point.add((float) (origin.x - emitter.fxOriginX()), (float) (origin.y - emitter.fxOriginY()), (float)
                    (origin.z - emitter.fxOriginZ()));
            intoShape(particle, emitter, point, way);
        }
        return point.isFinite() && way.isFinite();
    }

    /** Where in the level places on {@code surface} are measured from, for the particles of {@code emitter}. */
    static Vec3 originOf(BodySurface surface, ParticleConfig config, IParticleEmitter emitter) {
        PhotonFxExecutor placed = placed(config, emitter);
        return placed == null ? surface.origin() : placed.ownerPlace();
    }

    /** The way the body faces in the same: null for as it does in this tick. */
    @Nullable
    static Vector3fc facingOf(ParticleConfig config, IParticleEmitter emitter) {
        PhotonFxExecutor placed = placed(config, emitter);
        return placed == null ? null : placed.ownerFacing();
    }

    /**
     * What stays with the effect is put in its space as the last frame left it, up to two ticks' way behind the body. The
     * executor that knows where that had the body, for such particles; null for any other.
     */
    @Nullable
    private static PhotonFxExecutor placed(ParticleConfig config, IParticleEmitter emitter) {
        return config.getSimulationSpace() == ParticleConfig.Space.Local
                        && emitter.getEffectExecutor() instanceof PhotonFxExecutor ours
                        && ours.ownerPlace() != null
                ? ours
                : null;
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
