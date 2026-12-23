package com.lowdragmc.entitystudio.client.fx.surface;

import com.lowdragmc.photon.client.fx.IEffectExecutor;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import com.lowdragmc.photon.client.gameobject.RuntimeValue;
import com.lowdragmc.photon.client.gameobject.emitter.data.EmissionSetting;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.Constant;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * How many particles an emitter on a body's surface gives off: as many as its author set on a body of a player's size,
 * more on a larger one, fewer from afar and once there are very many. An emitter's Max Particles is what no body, however
 * large, goes over.
 */
public final class SurfaceAmount {

    /** Square blocks of a player that can be seen, all round. */
    static final float PLAYER_AREA = 6f;

    /** Blocks away up to which a body of a player's size has all of its particles, and from which on it has none. */
    private static final double ALL_WITHIN = 24;

    private static final double NONE_FROM = 64;
    /** Particles on all the bodies together before each gives off fewer. */
    static final int MANY = 2000;
    /** How much of the way to where it should be {@link #share} goes in a tick: what it changes is seen only later. */
    private static final float APPROACH = 0.05f;

    /** Those in {@link #alive}: an effect played fast ticks several times in one of the client's. */
    private static final Set<ParticleEmitter> COUNTED = Collections.newSetFromMap(new IdentityHashMap<>());

    private static int alive;
    private static float share = 1f;

    private SurfaceAmount() {}

    /** An author's number, times one's own. */
    private static final class Times extends Constant {
        private final NumberFunction of;
        private float times;

        Times(NumberFunction of) {
            this.of = of;
        }

        @Override
        public Number get(RandomSource random, float t) {
            return of.get(random, t).floatValue() * times;
        }

        @Override
        public Number get(float t, Supplier<Float> lerp) {
            return of.get(t, lerp).floatValue() * times;
        }
    }

    /** Called for each object of an effect, each tick, before it gives off anything. */
    public static void apply(IFXObject object, IEffectExecutor executor) {
        BodySurfaceShape shape = BodySurfaceShape.of(object);
        if (shape == null || !shape.isAmountByArea() || !(object instanceof ParticleEmitter emitter)) {
            return;
        }
        float times = 1f;
        if (emitter.runtime().shape.isEnable()) {
            // an editor's preview, and what is made up for at once, are as full as they can be
            boolean live = executor.getLevel() == Minecraft.getInstance().level && !BodySurfaces.isCatchingUp();
            if (live && COUNTED.add(emitter)) {
                alive += emitter.getParticleAmount();
            }
            if (emitter.hasEnded()) {
                return; // gives off nothing more: its body's surface is not kept for what is still in the air
            }
            times = times(executor, live);
        }
        var emission = emitter.runtime().emission;
        multiply(emission.emissionRate, times);
        if (emission.getDistanceMode() == EmissionSetting.DistanceMode.Density) {
            multiply(emission.distanceRate, times);
        }
    }

    private static float times(IEffectExecutor executor, boolean live) {
        if (live && BodySurfaces.isOutOfSight(executor)) {
            return 0f;
        }
        float area = BodySurfaces.of(executor).area();
        float times = area / PLAYER_AREA;
        return live ? times * near(executor.owner(), area) * share : times;
    }

    private static void multiply(RuntimeValue<NumberFunction> rate, float times) {
        if (!rate.isOverridden()) {
            rate.set(new Times(rate.authored()));
        }
        // else a script's or the effect's own timeline, which is left alone
        if (rate.get() instanceof Times ours) {
            ours.times = times;
        }
    }

    private static float near(@Nullable Entity entity, float area) {
        if (entity == null) {
            return 1f;
        }
        // a body nothing moves has no box
        double size = entity.getBbHeight() > 0f
                ? Math.max(entity.getBbHeight() / 1.8, entity.getBbWidth())
                : Math.sqrt(area / PLAYER_AREA);
        double away = Math.sqrt(entity.distanceToSqr(
                        Minecraft.getInstance().gameRenderer.getMainCamera().getPosition()))
                / (Math.max(1.0, size) * Entity.getViewScale());
        return (float) Mth.clamp((NONE_FROM - away) / (NONE_FROM - ALL_WITHIN), 0.0, 1.0);
    }

    /** @param running false while the level's effects stand still, and there are as many as before without being counted */
    static void onClientTick(boolean running) {
        if (running) {
            share = next(share, alive);
        }
        alive = 0;
        COUNTED.clear();
    }

    /** The share after {@code share}, with which there are {@code alive}: towards the one there would be {@link #MANY} with. */
    static float next(float share, int alive) {
        float all = alive / share;
        return Mth.lerp(APPROACH, share, all > MANY ? Math.max(0.02f, MANY / all) : 1f);
    }
}
