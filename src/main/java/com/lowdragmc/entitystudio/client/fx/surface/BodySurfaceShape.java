package com.lowdragmc.entitystudio.client.fx.surface;

import com.lowdragmc.entitystudio.client.fx.PhotonFxExecutor;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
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

/**
 * A Photon emission shape: the surface of the body the effect plays on, whatever that body is. Beside Photon's own box and
 * sphere in an emitter's shapes.
 */
@LDLRegisterClient(name = "es_body_surface", registry = "photon:shape")
public class BodySurfaceShape implements IShape {

    public enum Faces {
        ALL,
        NOT_DOWN,
        UP;

        boolean takes(float normalY) {
            return switch (this) {
                case ALL -> true;
                case NOT_DOWN -> normalY > -0.5f;
                case UP -> normalY > 0.5f;
            };
        }
    }

    public enum Direction {
        UP,
        OUTWARD
    }

    @Configurable(name = "es.body_surface.faces", tips = "es.body_surface.faces.tips")
    private Faces faces = Faces.NOT_DOWN;

    @Configurable(name = "es.body_surface.direction", tips = "es.body_surface.direction.tips")
    private Direction direction = Direction.UP;

    @Configurable(name = "es.body_surface.offset", tips = "es.body_surface.offset.tips")
    @ConfigNumber(
            range = {-10, 10},
            wheel = 0.01)
    private float offset;

    @Configurable(name = "es.body_surface.amount_by_area", tips = "es.body_surface.amount_by_area.tips")
    private boolean amountByArea = true;

    private final Vector3f point = new Vector3f();
    private final Vector3f normal = new Vector3f();

    public BodySurfaceShape() {}

    public BodySurfaceShape(Faces faces, Direction direction, float offset) {
        this.faces = faces;
        this.direction = direction;
        this.offset = offset;
    }

    public boolean isAmountByArea() {
        return amountByArea;
    }

    /** The one {@code object} gives off its particles from; null for any other emitter, and any other object. */
    @Nullable
    static BodySurfaceShape of(IFXObject object) {
        return object instanceof ParticleEmitter emitter
                        && emitter.config.shape.getShape() instanceof BodySurfaceShape shape
                ? shape
                : null;
    }

    @Override
    public void nextPosVel(
            TileParticle particle, IParticleEmitter emitter, Vector3f position, Vector3f rotation, Vector3f scale) {
        BodySurface surface = BodySurfaces.of(emitter.getEffectExecutor());
        if (!find(surface, particle)) {
            particle.setRemoved(true);
            return;
        }
        point.fma(offset, normal);
        if (direction == Direction.UP) {
            normal.set(0f, 1f, 0f);
        }
        if (surface != BoxSurface.SOMEBODY) {
            Vec3 origin = originOf(surface, particle, emitter);
            point.add((float) (origin.x - emitter.fxOriginX()), (float) (origin.y - emitter.fxOriginY()), (float)
                    (origin.z - emitter.fxOriginZ()));
            intoShape(particle, emitter);
            // an effect scaled to nothing has no way back into its space
            if (!point.isFinite() || !normal.isFinite()) {
                particle.setRemoved(true);
                return;
            }
        }
        particle.setSimPos(point.add(position).add(particle.getSimPosWithoutNoise()), true);
        // the speed Photon's own shapes start at, for Start Speed to mean the same
        particle.setInternalVelocity(normal.mul(0.05f));
    }

    private static Vec3 originOf(BodySurface surface, TileParticle particle, IParticleEmitter emitter) {
        // what stays with the effect is put in its space as the last frame left it, a tick's way behind the body
        if (particle.getConfig().getSimulationSpace() == ParticleConfig.Space.Local
                && emitter.getEffectExecutor() instanceof PhotonFxExecutor ours
                && ours.ownerPlace() != null) {
            return ours.ownerPlace();
        }
        return surface.origin();
    }

    private boolean find(BodySurface surface, TileParticle particle) {
        for (int i = 0; i < Triangles.TRIES; i++) {
            if (!surface.sample(particle.getRandomSource(), point, normal)) {
                return false;
            }
            if (faces.takes(normal.y)) {
                return true;
            }
        }
        return false;
    }

    /** From the effect's space into the one a shape puts particles in: back through what Photon is to do with them. */
    private void intoShape(TileParticle particle, IParticleEmitter emitter) {
        ParticleConfig.ScalingMode mode = particle.getRuntime().getScalingMode();
        if (particle.getConfig().getSimulationSpace() == ParticleConfig.Space.Local) {
            Matrix4f into = emitter.getFxToSim();
            into.transformPosition(point);
            into.transformDirection(normal);
            if (mode == ParticleConfig.ScalingMode.Shape) {
                point.div(emitter.transform().scale());
            }
        } else {
            Matrix4f from = mode == ParticleConfig.ScalingMode.Local && emitter instanceof ParticleEmitter particles
                    ? particles.getEffectiveEmitterToFx()
                    : emitter.fxLocalToWorld();
            Matrix4f into = from.invert(new Matrix4f());
            into.transformPosition(point);
            into.transformDirection(normal);
        }
        if (normal.lengthSquared() > 0f) {
            normal.normalize();
        }
    }
}
