package com.lowdragmc.entitystudio.core.wind;

import org.joml.Vector3f;

/**
 * The wind at one point of a level (doc 72 §4.8): a direction, a speed and the two gust amounts, each the average of
 * the sources reaching the point, weighted by how strongly each reaches it. Filled by a {@link WindQuery}; one per
 * caller, reused, so asking allocates nothing.
 *
 * <p>The direction is a unit vector along the level's axes and the speed is in blocks per second; the wind's velocity
 * is the two multiplied ({@link #velocity}). With no source reaching the point the air is still: speed 0, direction
 * +X. With sources reaching it at no strength the direction is nothing at all, as their weights are.
 *
 * <p>The gust amounts are carried for whoever reads them; the cloth and the physics chains blow at the steady speed.
 *
 * @implNote Unreal's {@code FWindData} with the accumulation of {@code FScene::GetWindParameters_GameThread}
 *     ({@code RendererScene.cpp:3875-3905}): {@link #begin}, one {@code add…} per source
 *     ({@code FWindSourceSceneProxy::GetWindParameters}, {@code WindDirectionalSource.cpp:92-125}), {@link #finish}
 *     ({@code NormalizeByTotalWeight}, then the {@code (1, 0, 0)} of no active source). Unreal's wind speeds are metres
 *     per second, which a block is. Two deviations, both where Unreal divides by nothing: a point source asked about at
 *     its very centre has no direction to blow in and adds none (Unreal's is NaN), and one with no radius reaches
 *     nothing (Unreal's editor clamps the radius to at least 0.1 cm, its setter does not).
 */
public final class WindSample {

    /** Unreal's {@code UE_SMALL_NUMBER}, {@code FVector::Normalize}'s default tolerance on the squared length */
    private static final float SMALL_NUMBER = 1.0e-8f;

    public float directionX = 1, directionY, directionZ;
    /** Blocks per second */
    public float speed;

    public float minGustAmount, maxGustAmount;

    private float totalWeight;
    private int sources;

    /** Starts an accumulation: nothing reached yet. */
    public WindSample begin() {
        directionX = directionY = directionZ = 0;
        speed = minGustAmount = maxGustAmount = 0;
        totalWeight = 0;
        sources = 0;
        return this;
    }

    /**
     * A source blowing the same everywhere, its weight its strength.
     *
     * @param directionX the way it blows, a unit vector along the level's axes
     */
    public void addDirectional(
            float directionX,
            float directionY,
            float directionZ,
            float strength,
            float speed,
            float minGustAmount,
            float maxGustAmount) {
        add(directionX, directionY, directionZ, speed, minGustAmount, maxGustAmount, strength);
    }

    /**
     * A source blowing out from a point, reaching {@code radius}: away from it, its speed and gusts falling off as
     * {@code 1 − (d / r)²} and its weight as {@code (r − d) / r × strength}. Past its radius it reaches nothing, and
     * does not count as a source here.
     *
     * @param offsetX the point asked about, less the source's place: blocks
     * @return whether it reached the point
     */
    public boolean addPoint(
            double offsetX,
            double offsetY,
            double offsetZ,
            float strength,
            float speed,
            float minGustAmount,
            float maxGustAmount,
            float radius) {
        double distance = Math.sqrt(offsetX * offsetX + offsetY * offsetY + offsetZ * offsetZ);
        if (!(radius > 0) || !(distance <= radius)) {
            return false;
        }
        // Unreal mimics a point light's attenuation with a falloff exponent of 1
        double falloff = Math.max(1.0 - (distance * distance) / ((double) radius * radius), 0.0);
        float dx = 0, dy = 0, dz = 0;
        if (distance > 0) {
            dx = (float) (offsetX / distance);
            dy = (float) (offsetY / distance);
            dz = (float) (offsetZ / distance);
        }
        float weight = (float) ((radius - distance) / radius) * strength;
        add(
                dx,
                dy,
                dz,
                (float) (speed * falloff),
                (float) (minGustAmount * falloff),
                (float) (maxGustAmount * falloff),
                weight);
        return true;
    }

    private void add(
            float directionX,
            float directionY,
            float directionZ,
            float speed,
            float minGustAmount,
            float maxGustAmount,
            float weight) {
        // one source that answers no number would leave the wind of the whole level none
        if (!Float.isFinite(
                (speed + minGustAmount + maxGustAmount + directionX + directionY + directionZ) * weight + weight)) {
            return;
        }
        this.speed += speed * weight;
        this.minGustAmount += minGustAmount * weight;
        this.maxGustAmount += maxGustAmount * weight;
        this.directionX += directionX * weight;
        this.directionY += directionY * weight;
        this.directionZ += directionZ * weight;
        totalWeight += weight;
        sources++;
    }

    /** Ends the accumulation: the weighted averages, the direction a unit vector again. */
    public WindSample finish() {
        if (totalWeight > 0) {
            speed /= totalWeight;
            minGustAmount /= totalWeight;
            maxGustAmount /= totalWeight;
            directionX /= totalWeight;
            directionY /= totalWeight;
            directionZ /= totalWeight;
            float lengthSquared = directionX * directionX + directionY * directionY + directionZ * directionZ;
            if (lengthSquared > SMALL_NUMBER) {
                float inverse = (float) (1 / Math.sqrt(lengthSquared));
                directionX *= inverse;
                directionY *= inverse;
                directionZ *= inverse;
            }
        }
        if (sources == 0) {
            directionX = 1;
            directionY = directionZ = 0;
        }
        return this;
    }

    /** How many sources reached the point, at any strength. */
    public int sources() {
        return sources;
    }

    /** The wind's velocity, blocks per second along the level's axes: the direction times the speed. */
    public Vector3f velocity(Vector3f dest) {
        return dest.set(directionX * speed, directionY * speed, directionZ * speed);
    }

    public WindSample set(WindSample other) {
        directionX = other.directionX;
        directionY = other.directionY;
        directionZ = other.directionZ;
        speed = other.speed;
        minGustAmount = other.minGustAmount;
        maxGustAmount = other.maxGustAmount;
        totalWeight = other.totalWeight;
        sources = other.sources;
        return this;
    }
}
