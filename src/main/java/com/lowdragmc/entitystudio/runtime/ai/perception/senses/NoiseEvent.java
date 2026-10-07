package com.lowdragmc.entitystudio.runtime.ai.perception.senses;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * <b>A noise</b> — Unreal's {@code FAINoiseEvent} ({@code AISense_Hearing.h:14-61}).
 *
 * @param location   where it was made
 * @param loudness   how loud: a listener hears it as far as its hearing range times this
 * @param instigator who made it — the stimulus's source; a noise nobody made is not heard, as Unreal's
 * @param maxRange   no farther than this times the loudness, blocks; 0 for no limit but the listener's
 * @param tag        what kind of noise — a game event's id for one of vanilla's
 * @param vibration  whether it is one of vanilla's vibrations, heard by vanilla's rules: wool between it and a listener
 *                   muffles it, and the body that made it does not hear it — its own steps are no news to it. A noise
 *                   reported on purpose is not one, and is heard as Unreal's are
 */
public record NoiseEvent(Vec3 location, float loudness, Entity instigator, float maxRange, String tag,
                         boolean vibration) {
}
