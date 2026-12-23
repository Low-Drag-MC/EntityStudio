package com.lowdragmc.entitystudio.client.fx.surface;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.math.Range;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.photon.client.fx.IEffectExecutor;
import com.lowdragmc.photon.client.gameobject.emitter.Emitter;
import com.lowdragmc.photon.client.gameobject.emitter.IParticleEmitter;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.Constant;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunctionConfig;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.RandomConstant;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.curve.Curve;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.curve.CurveConfig;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.curve.RandomCurve;
import com.lowdragmc.photon.client.gameobject.particle.TileParticle;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

/**
 * A Photon emission shape: a line round the body the effect plays on, whatever that body is. Where on it the particles
 * are given off can change as the effect goes on, for strands that wind up the body; or those given off together are
 * spread evenly all round it.
 */
@LDLRegisterClient(name = "es_around_body", registry = "photon:shape")
public class AroundBodyShape extends BodyShape {

    /** How long the line round a player is, close to it. */
    private static final float PLAYER_ROUND = 2.4f;

    @Configurable(name = "es.around_body.height", tips = "es.around_body.height.tips")
    @NumberFunctionConfig(
            types = {Constant.class, RandomConstant.class, Curve.class, RandomCurve.class},
            defaultValue = 0.5,
            wheelDur = 0.01f,
            curveConfig =
                    @CurveConfig(
                            bound = {0, 1},
                            xAxis = "duration",
                            yAxis = "height"))
    private NumberFunction height = NumberFunction.constant(0.5f);

    @Configurable(name = "es.around_body.turn", tips = "es.around_body.turn.tips")
    @NumberFunctionConfig(
            types = {Constant.class, RandomConstant.class, Curve.class, RandomCurve.class},
            wheelDur = 0.01f,
            curveConfig =
                    @CurveConfig(
                            bound = {0, 1},
                            xAxis = "duration",
                            yAxis = "rounds"))
    private NumberFunction turn = NumberFunction.constant(0f);

    @Configurable(name = "es.around_body.away", tips = "es.around_body.away.tips")
    @NumberFunctionConfig(
            types = {Constant.class, RandomConstant.class, Curve.class, RandomCurve.class},
            defaultValue = 0.2,
            wheelDur = 0.01f,
            curveConfig =
                    @CurveConfig(
                            bound = {0, 1},
                            xAxis = "duration",
                            yAxis = "blocks"))
    private NumberFunction away = NumberFunction.constant(0.2f);

    @Configurable(name = "es.around_body.outline", tips = "es.around_body.outline.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.01)
    private Range outline = Range.of(0f, 1f);

    @Configurable(name = "es.around_body.strands", tips = "es.around_body.strands.tips")
    @ConfigNumber(
            range = {1, 64},
            type = ConfigNumber.Type.INTEGER)
    private int strands = 1;

    @Configurable(name = "es.around_body.spacing", tips = "es.around_body.spacing.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.05)
    private float spacing;

    @Configurable(name = "es.around_body.rows_in_order", tips = "es.around_body.rows_in_order.tips")
    private boolean rowsInOrder;

    @Configurable(name = "es.around_body.direction", tips = "es.around_body.direction.tips")
    private BodySurfaceShape.Direction direction = BodySurfaceShape.Direction.OUTWARD;

    @Configurable(name = "es.around_body.amount_by_length", tips = "es.around_body.amount_by_length.tips")
    private boolean amountByLength = true;

    private final Vector3f point = new Vector3f();
    private final Vector3f way = new Vector3f();

    public AroundBodyShape() {}

    /**
     * @param height how high up the body, as a share of its height, over the emitter's duration
     * @param turn   how far round it from where it faces, in rounds, over the emitter's duration
     * @param away   how far from it, in blocks on a body of a player's size, over the emitter's duration
     */
    public AroundBodyShape(NumberFunction height, NumberFunction turn, NumberFunction away) {
        this.height = height;
        this.turn = turn;
        this.away = away;
    }

    /** Goes round only what of the body is between these shares of its height. */
    public AroundBodyShape outline(float from, float to) {
        this.outline = Range.of(from, to);
        return this;
    }

    /** Gives them off in turn to this many places, evenly spread round the body. */
    public AroundBodyShape strands(int strands) {
        this.strands = strands;
        return this;
    }

    /** Spreads those given off together all round the body, this far apart, and drops those there is no room for. */
    public AroundBodyShape spacing(float spacing) {
        this.spacing = spacing;
        return this;
    }

    /** Gives those given off together a row each of a texture sheet with a random one, from its first on. */
    public AroundBodyShape rowsInOrder() {
        this.rowsInOrder = true;
        return this;
    }

    public AroundBodyShape direction(BodySurfaceShape.Direction direction) {
        this.direction = direction;
        return this;
    }

    @Override
    boolean isAmountBySize() {
        return amountByLength;
    }

    @Override
    float times(BodySurface surface, IEffectExecutor executor) {
        BodyOutline round = round(surface, executor);
        return round.length(0f) / (round.size() * PLAYER_ROUND);
    }

    private BodyOutline round(BodySurface surface, IEffectExecutor executor) {
        return BodyOutline.of(
                executor,
                surface,
                outline.getMin().floatValue(),
                outline.getMax().floatValue());
    }

    @Override
    public void nextPosVel(
            TileParticle particle, IParticleEmitter emitter, Vector3f position, Vector3f rotation, Vector3f scale) {
        BodySurface surface = BodySurfaces.of(emitter.getEffectExecutor());
        BodyOutline round = round(surface, emitter.getEffectExecutor());
        int index = particle.getParticleBatchIndex();
        int count = particle.getParticleBatchCount();
        float t = emitter.getT();
        if (spacing <= 0f && emitter instanceof Emitter timed && timed.getLifetime() > 0) {
            // those given off in one tick are along the way it went in that tick
            t = Math.max(0f, t - (1f - (index + 1f) / count) / timed.getLifetime());
        }
        float off = away.get(particle.getRandomSource(), t).floatValue() * round.size();
        float around = turn.get(particle.getRandomSource(), t).floatValue();
        int places =
                spacing > 0f ? Mth.clamp(Math.round(round.length(off) / (spacing * round.size())), 1, count) : count;
        if (round.isEmpty() || index >= places) {
            particle.setRemoved(true);
            return;
        }
        around += spacing > 0f ? (float) index / places : (float) (particle.getSerial() % strands) / strands;
        if (rowsInOrder) {
            // asked for first, it is what Photon picks the row by
            particle.getMemRandom("randomRow", random -> (index + 0.5f) / places);
        }
        point.y = round.height(height.get(particle.getRandomSource(), t).floatValue());
        round.at(off, around, point, way);
        if (direction == BodySurfaceShape.Direction.UP) {
            way.set(0f, 1f, 0f);
        }
        put(particle, emitter, surface, point, way, position);
    }
}
