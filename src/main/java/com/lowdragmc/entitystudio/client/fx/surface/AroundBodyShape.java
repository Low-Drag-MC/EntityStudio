package com.lowdragmc.entitystudio.client.fx.surface;

import com.lowdragmc.entitystudio.client.fx.PhotonFxExecutor;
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
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import com.lowdragmc.photon.client.gameobject.particle.IParticle;
import com.lowdragmc.photon.client.gameobject.particle.TileParticle;
import java.util.Queue;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

/**
 * A Photon emission shape: a line round the body the effect plays on, whatever that body is. Where on it the particles
 * are given off can change as the effect goes on, for strands that wind up the body; or those given off together are
 * spread evenly all round it. They may stay on it as well, for a ring that goes over a body of any height.
 */
@LDLRegisterClient(name = "es_around_body", registry = "photon:shape")
public class AroundBodyShape extends BodyShape {

    /** How long the line round a player is, close to it. */
    private static final float PLAYER_ROUND = 2.4f;
    /** How far off the largest body its particles are still seen to. */
    private static final float BEYOND = 4.5f;

    /** What a particle that stays on the line remembers of how it was given off. */
    private static final String SHARE = "es_around_share";
    /** For one put somewhere by other means, which are not to have it moved. */
    private static final float NOT_OURS = -1f;

    private static final String MOVED_X = "es_around_moved_x";
    private static final String MOVED_Y = "es_around_moved_y";
    private static final String MOVED_Z = "es_around_moved_z";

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

    @Configurable(name = "es.around_body.over_lifetime", tips = "es.around_body.over_lifetime.tips")
    private boolean overLifetime;

    private final Vector3f point = new Vector3f();
    private final Vector3f way = new Vector3f();
    private final Vector3f moved = new Vector3f();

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

    /** Keeps them on the line, going up, round and away over each one's own life. */
    public AroundBodyShape overLifetime() {
        this.overLifetime = true;
        return this;
    }

    @Override
    void tick(ParticleEmitter emitter, IEffectExecutor executor) {
        super.tick(emitter, executor);
        if (!overLifetime
                || emitter.getParticleAmount() == 0
                || !emitter.runtime().shape.isEnable()
                || !(executor instanceof PhotonFxExecutor ours)) {
            return;
        }
        Watch watch = ours.keep(Watch.class, Watch::new);
        if (BodySurfaces.isLive(ours) && watch.isUnseen(ours)) {
            return;
        }
        BodySurface surface = BodySurfaces.of(ours);
        BodyOutline round = round(surface, ours);
        if (round.isEmpty()) {
            return;
        }
        round.turnTo(facingOf(emitter.config, emitter));
        for (Queue<IParticle> queue : emitter.getParticles().values()) {
            for (IParticle each : queue) {
                if (each instanceof TileParticle particle && particle.isAlive()) {
                    keepOn(round, particle, emitter, surface, watch.wasUnseen());
                }
            }
        }
    }

    private void keepOn(
            BodyOutline round, TileParticle particle, ParticleEmitter emitter, BodySurface surface, boolean atOnce) {
        float share = particle.getMemRandom(SHARE, random -> NOT_OURS);
        if (share == NOT_OURS) {
            return;
        }
        // how old it is to be at the end of this tick, as what else changes over its life goes by
        float t = particle.getT(Math.max(0f, 1f - particle.getDelay()));
        find(particle, round, t, off(particle, round, t), around(particle, t) + share);
        moved.set(particle.getMemRandom(MOVED_X), particle.getMemRandom(MOVED_Y), particle.getMemRandom(MOVED_Z));
        move(particle, emitter, surface, point, way, moved);
        if (atOnce) {
            particle.syncOrigin();
        }
    }

    /** Whether a body can be seen, for its particles to be left where they are while it cannot. One to an effect. */
    private static final class Watch {

        private int outOfSightAt = BodySurfaces.NEVER;
        private int unseenAt = BodySurfaces.NEVER;

        boolean isUnseen(IEffectExecutor executor) {
            int now = BodySurfaces.levelNow();
            if (BodySurfaces.isOutOfSight(executor, BEYOND)) {
                outOfSightAt = now;
            } else if (!wasUnseen()
                    || now - outOfSightAt >= DrawnSurface.DRAWN_TICKS
                    // no more than the box of one come back into view is known until it is drawn
                    || BodySurfaces.isReady(executor)) {
                return false;
            }
            unseenAt = now;
            return true;
        }

        /** Whether it was so in the last tick: they are not to fly to where they belong now. */
        boolean wasUnseen() {
            return unseenAt >= BodySurfaces.levelNow() - 1;
        }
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
        round.turnTo(facingOf(particle.getConfig(), emitter));
        int index = particle.getParticleBatchIndex();
        int count = particle.getParticleBatchCount();
        float t = overLifetime ? 0f : emitter.getT();
        if (!overLifetime && spacing <= 0f && emitter instanceof Emitter timed && timed.getLifetime() > 0) {
            // those given off in one tick are along the way it went in that tick
            t = Math.max(0f, t - (1f - (index + 1f) / count) / timed.getLifetime());
        }
        float off = off(particle, round, t);
        float around = around(particle, t);
        int places =
                spacing > 0f ? Mth.clamp(Math.round(round.length(off) / (spacing * round.size())), 1, count) : count;
        if (round.isEmpty() || index >= places) {
            particle.setRemoved(true);
            return;
        }
        float share = spacing > 0f ? (float) index / places : (float) (particle.getSerial() % strands) / strands;
        if (rowsInOrder) {
            // asked for first, it is what Photon picks the row by
            particle.getMemRandom("randomRow", random -> (index + 0.5f) / places);
        }
        if (overLifetime) {
            particle.getMemRandom(SHARE, random -> share);
            particle.getMemRandom(MOVED_X, random -> position.x);
            particle.getMemRandom(MOVED_Y, random -> position.y);
            particle.getMemRandom(MOVED_Z, random -> position.z);
        }
        find(particle, round, t, off, around + share);
        put(particle, emitter, surface, point, way, position);
        if (overLifetime) {
            particle.mulInternalVelocity(STILL);
        }
    }

    /** Sets {@link #point} and {@link #way} to where {@code particle} is at {@code t}. */
    private void find(TileParticle particle, BodyOutline round, float t, float off, float around) {
        point.y = round.height(value(height, particle, t, "es_around_height"));
        round.at(off, around, point, way);
        if (direction == BodySurfaceShape.Direction.UP) {
            way.set(0f, 1f, 0f);
        }
    }

    private float off(TileParticle particle, BodyOutline round, float t) {
        return value(away, particle, t, "es_around_away") * round.size();
    }

    private float around(TileParticle particle, float t) {
        return value(turn, particle, t, "es_around_turn");
    }

    /** One that is asked again as the particle goes on is between a random function's two the same way each time. */
    private float value(NumberFunction of, TileParticle particle, float t, String key) {
        return (overLifetime ? of.get(t, () -> particle.getMemRandom(key)) : of.get(particle.getRandomSource(), t))
                .floatValue();
    }
}
