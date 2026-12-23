package com.lowdragmc.entitystudio.client.fx.surface;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.photon.client.fx.IEffectExecutor;
import com.lowdragmc.photon.client.gameobject.emitter.IParticleEmitter;
import com.lowdragmc.photon.client.gameobject.particle.TileParticle;
import org.joml.Vector3f;

/**
 * A Photon emission shape: the surface of the body the effect plays on, whatever that body is. Beside Photon's own box and
 * sphere in an emitter's shapes.
 */
@LDLRegisterClient(name = "es_body_surface", registry = "photon:shape")
public class BodySurfaceShape extends BodyShape {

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

    @Override
    boolean isAmountBySize() {
        return amountByArea;
    }

    @Override
    float times(BodySurface surface, IEffectExecutor executor) {
        return surface.area() / SurfaceAmount.PLAYER_AREA;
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
        put(particle, emitter, surface, point, normal, position);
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
}
